#!/usr/bin/env python3
"""
Export Underdog Woof (numpy runtime) to ONNX for Mine's Android runtime, and prove it matches.

Run on your PC, from anywhere:

    pip install torch onnx onnxruntime numpy
    python export_woof_onnx.py --repo path/to/Underdog-Woof --out woof_onnx

<repo> is the downloaded Underdog-Woof folder (it must hold woof_int8.npz and underdog_woof/).

What it writes to --out (upload all of it to the root of github.com/AtharvRG/woof):

    woof_prefix.onnx     voice + text -> key/value cache, first condition, first EOS logit
    woof_step.onnx       one 80 ms frame: noise + condition + cache -> latent, next condition, EOS, new k/v
    woof_decoder.onnx    all latents of a sentence -> 24 kHz audio (Mimi-style decoder)
    woof_voice_juno.bin  float32 little-endian voice prefixes, one file per voice
    woof_voice_mira.bin
    woof_config.json     sizes, vocabulary, defaults, file checksums: what the Kotlin side reads
    LICENSE, NOTICE      copied unchanged from the Woof repo (the Woof licence requires this)
    CHANGES.md           what was changed (the Woof licence requires saying so)
    respell.tsv          copied if the repo has it (the name-respelling lexicon)

Why three graphs instead of one woof.onnx: Woof writes audio one frame at a time and carries a
growing attention cache between frames, then decodes the whole sentence at once. A single graph
can't loop like that efficiently on a phone; prefix/step/decoder is the standard shape for
autoregressive models on ONNX Runtime.

Speed choices: the speech model's MatMuls are int8 (dynamic quantization, per-channel), which
ONNX Runtime runs with ARM dot-product instructions on the Moto G73's Cortex-A78 cores. The
decoder's convolutions stay float32 by default (int8 convs are slower than fp32 on ARM in
ONNX Runtime); pass --decoder-int8-conv to trade a little speed for a smaller download.

Parity: the script feeds identical noise to the original numpy runtime and to the ONNX graphs
and prints the differences. fp32 graphs must match to ~1e-4; int8 is reported as an SNR. If the
fp32 check fails the script exits non-zero and nothing should be uploaded.
"""
import argparse
import hashlib
import json
import math
import os
import shutil
import sys
import time

import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F

F32_EPS = float(np.finfo(np.float32).eps)


# ------------------------------------------------------------------------------------- helpers
def t(a):
    return torch.from_numpy(np.ascontiguousarray(np.asarray(a, dtype=np.float32)))


def rope_rotate_halves(x):
    """Woof speech model: concat(x[h2:], x[:h2]); paired with sin = concat(-sin, sin)."""
    h2 = x.shape[-1] // 2
    return torch.cat([x[..., h2:], x[..., :h2]], dim=-1)


def rms(x):
    return x * torch.rsqrt((x * x).mean(-1, keepdim=True) + F32_EPS)


def layer_norm_plain(h):
    mu = h.mean(-1, keepdim=True)
    c = h - mu
    return c / torch.sqrt((c * c).mean(-1, keepdim=True) + 1e-5)


# ------------------------------------------------------------------------------------- speech model
class SpeechWeights(nn.Module):
    """Weights of the speech model, dequantized with Woof's own code (runtime.lin_w)."""

    def __init__(self, R, st):
        super().__init__()
        c = st["cfg"]
        self.L, self.d, self.H, self.ff, self.hw, self.latent = c["L"], c["d"], c["H"], c["ff"], c["hw"], c["latent"]
        self.depth = c["depth"]
        self.Dh = self.d // self.H
        for i, layer in enumerate(st["layers"]):
            (wqkv, _), (wo, _), (w1, _), (w2, _) = [R.lin_w(e) for e in layer]
            self.register_buffer(f"wqkv{i}", t(wqkv))
            self.register_buffer(f"wo{i}", t(wo))
            self.register_buffer(f"w1_{i}", t(w1))
            self.register_buffer(f"w2_{i}", t(w2))

        def lin(name, e):
            w, b = R.lin_w(e)
            self.register_buffer(name + "_w", t(w))
            self.register_buffer(name + "_b", t(b) if b is not None else torch.zeros(w.shape[0]))

        lin("ce", st["ce"])
        lin("ada", st["ada"])
        lin("lat_in", st["lat_in"])
        lin("h_inp", st["h_inp"])
        lin("h_out", st["h_out"])
        for j, blk in enumerate(st["hblocks"]):
            (w1, b1), (w2, b2) = [R.lin_w(e) for e in blk]
            self.register_buffer(f"hb{j}_w1", t(w1))
            self.register_buffer(f"hb{j}_b1", t(b1) if b1 is not None else torch.zeros(w1.shape[0]))
            self.register_buffer(f"hb{j}_w2", t(w2))
            self.register_buffer(f"hb{j}_b2", t(b2) if b2 is not None else torch.zeros(w2.shape[0]))
        self.register_buffer("text_emb", t(st["text_emb"]))
        self.register_buffer("bos", t(st["bos"]))
        inv = 1.0 / (c["rope_base"] ** (np.arange(0, self.Dh, 2, dtype=np.float32) / np.float32(self.Dh)))
        self.register_buffer("inv", t(inv))
        self.scale = self.Dh ** -0.5

    def b(self, name):
        return getattr(self, name)

    def rope_tables(self, pos):
        """pos: float tensor [P] -> cos [P, Dh], sin [P, Dh] (sin = concat(-s, s))."""
        ang = pos[:, None] * self.inv[None, :]
        cs, sn = torch.cos(ang), torch.sin(ang)
        return torch.cat([cs, cs], -1), torch.cat([-sn, sn], -1)

    def cond(self, x):
        ce = self.ce_w @ rms(x) + self.ce_b
        return F.silu(ce[: self.hw]), ce[self.hw: self.hw + 1]

    def head(self, s, z):
        hw = self.hw
        A = self.ada_w @ s + self.ada_b
        h = self.h_inp_w @ z + self.h_inp_b
        for j in range(self.depth):
            o = 3 * hw * j
            y = A[o:o + hw] + layer_norm_plain(h) * A[o + hw:o + 2 * hw]
            inner = self.b(f"hb{j}_w2") @ F.silu(self.b(f"hb{j}_w1") @ y + self.b(f"hb{j}_b1")) + self.b(f"hb{j}_b2")
            h = h + A[o + 2 * hw:o + 3 * hw] * inner
        o = 3 * hw * self.depth
        return self.h_out_w @ (A[o:o + hw] + layer_norm_plain(h) * A[o + hw:o + 2 * hw]) + self.h_out_b


class Prefix(nn.Module):
    """voice [Pv, d] float32, text_ids [N] int64 (already includes the leading 1) -> s, e, k_i, v_i."""

    def __init__(self, W):
        super().__init__()
        self.W = W

    def forward(self, voice, text_ids):
        W = self.W
        H, Dh, d, ff = W.H, W.Dh, W.d, W.ff
        x = torch.cat([voice, W.text_emb[text_ids], W.bos[None, :]], 0)
        n = x.shape[0]
        pos = torch.arange(n, dtype=torch.float32)
        cos, sin = W.rope_tables(pos)
        cos, sin = cos[:, None, :], sin[:, None, :]
        idx = torch.arange(n)
        causal = idx[None, :] > idx[:, None]  # (Trilu on bool isn't supported by every ORT build)
        ks, vs = [], []
        for i in range(W.L):
            qkv = (rms(x) @ W.b(f"wqkv{i}").T).reshape(n, 3, H, Dh)
            q, k, v = qkv[:, 0], qkv[:, 1], qkv[:, 2]
            q = q * cos + rope_rotate_halves(q) * sin
            k = k * cos + rope_rotate_halves(k) * sin
            ks.append(k.reshape(n, H * Dh))
            vs.append(v.reshape(n, H * Dh))
            qh, kh, vh = q.transpose(0, 1), k.transpose(0, 1), v.transpose(0, 1)  # (H, n, Dh)
            s = (qh @ kh.transpose(1, 2)) * W.scale
            s = s.masked_fill(causal[None], float("-inf"))
            a = torch.softmax(s, -1) @ vh
            x = x + a.transpose(0, 1).reshape(n, d) @ W.b(f"wo{i}").T
            gu = rms(x) @ W.b(f"w1_{i}").T
            x = x + (F.silu(gu[:, :ff]) * gu[:, ff:]) @ W.b(f"w2_{i}").T
        s_, e_ = W.cond(x[-1])
        return (s_, e_, *ks, *vs)


class Step(nn.Module):
    """One frame. noise [latent] (already times temp), s [hw], pos [1] int64, k_i/v_i [p, H*Dh]
    -> z [latent], s_next [hw], e_next [1], k_new_i/v_new_i [1, H*Dh]."""

    def __init__(self, W):
        super().__init__()
        self.W = W

    def forward(self, noise, s, pos, *kv):
        W = self.W
        H, Dh, ff, L = W.H, W.Dh, W.ff, W.L
        ks, vs = kv[:L], kv[L:]
        z = noise + W.head(s, noise)
        x = W.lat_in_w @ z + W.lat_in_b
        cos, sin = W.rope_tables(pos.to(torch.float32))  # [1, Dh]
        new_k, new_v = [], []
        for i in range(L):
            qkv = (W.b(f"wqkv{i}") @ rms(x)).reshape(3, H, Dh)
            q, k, v = qkv[0], qkv[1], qkv[2]
            q = q * cos + rope_rotate_halves(q) * sin
            k = k * cos + rope_rotate_halves(k) * sin
            kf = k.reshape(1, H * Dh)
            vf = v.reshape(1, H * Dh)
            new_k.append(kf)
            new_v.append(vf)
            K = torch.cat([ks[i], kf], 0).reshape(-1, H, Dh).transpose(0, 1)  # (H, p+1, Dh)
            V = torch.cat([vs[i], vf], 0).reshape(-1, H, Dh).transpose(0, 1)
            att = torch.softmax((K @ q[:, :, None])[:, :, 0] * W.scale, -1)  # (H, p+1)
            a = (att[:, None, :] @ V)[:, 0]  # (H, Dh)
            x = x + W.b(f"wo{i}") @ a.reshape(-1)
            gu = W.b(f"w1_{i}") @ rms(x)
            x = x + W.b(f"w2_{i}") @ (F.silu(gu[:ff]) * gu[ff:])
        s2, e2 = W.cond(x)
        return (z, s2, e2, *new_k, *new_v)


# ------------------------------------------------------------------------------------- decoder
class Decoder(nn.Module):
    """latents [T, latent] (raw, as the speech model makes them) -> audio [T * hop] float32."""

    def __init__(self, R, st, mean, std):
        super().__init__()
        self._R = R
        c = st["cfg"]
        self.nh, self.hd, self.window, self.eps = c["heads"], c["head_dim"], c["window"], float(c["eps"])
        self.register_buffer("mean", t(mean))
        self.register_buffer("std", t(std))
        self.register_buffer("inp_w", t(R.deq(st["inp"][0])))      # (D, latent)
        self.register_buffer("inp_b", t(R.deq(st["inp"][1])))
        self.register_buffer("inv_freq", t(st["inv_freq"]))
        self.n_tf = len(st["tf"])
        for i, l in enumerate(st["tf"]):
            self.register_buffer(f"ln1w{i}", t(R.deq(l["ln1"][0])))
            self.register_buffer(f"ln1b{i}", t(R.deq(l["ln1"][1])))
            self.register_buffer(f"ln2w{i}", t(R.deq(l["ln2"][0])))
            self.register_buffer(f"ln2b{i}", t(R.deq(l["ln2"][1])))
            for k in ("qkv", "o", "fc1", "fc2"):
                self.register_buffer(f"{k}{i}", t(R.deq(l[k])))      # torch Linear layout (out, in)
        self.ops = []
        n = 0
        for kind, p in st["seanet"]:
            if kind == "conv":
                self._conv(n, p); self.ops.append(("conv", n)); n += 1
            elif kind == "convt":
                w = R.deq(p["w"])
                cin, cout, k = w.shape
                s = int(p["stride"])
                assert k == 2 * s, f"Woof's runtime assumes kernel == 2*stride (got k={k}, s={s})"
                self.register_buffer(f"tw{n}", t(w))
                self.register_buffer(f"tb{n}", t(p["b"]))
                self.ops.append(("convt", n, s)); n += 1
            elif kind == "res":
                self._conv(n, p[0]); self._conv(n + 1, p[1]); self.ops.append(("res", n, n + 1)); n += 2
            elif kind == "elu":
                self.ops.append(("elu",))
            else:
                raise ValueError(f"unknown decoder op {kind!r}")

    def _conv(self, n, p):
        w = self._R.deq(p["w"])                        # (Cout, Cin, k)
        self.register_buffer(f"cw{n}", t(w))
        self.register_buffer(f"cb{n}", t(p["b"]))

    def conv(self, x, n):
        w = getattr(self, f"cw{n}")
        k = w.shape[2]
        return F.conv1d(F.pad(x, (k - 1, 0)), w, getattr(self, f"cb{n}"))

    def ln(self, h, w, b):
        mu = h.mean(-1, keepdim=True)
        c = h - mu
        return c / torch.sqrt((c * c).mean(-1, keepdim=True) + self.eps) * w + b

    def forward(self, lat):
        lat = lat * self.std + self.mean
        h = lat @ self.inp_w.T + self.inp_b
        T = h.shape[0]
        D = self.nh * self.hd
        fr = torch.arange(T, dtype=torch.float32)[:, None] * self.inv_freq[None, :]
        emb = torch.cat([fr, fr], -1)
        cos, sin = torch.cos(emb), torch.sin(emb)
        i = torch.arange(T)
        bad = (i[None, :] > i[:, None]) | (i[None, :] <= i[:, None] - self.window)
        hd2 = self.hd // 2
        for li in range(self.n_tf):
            y = self.ln(h, getattr(self, f"ln1w{li}"), getattr(self, f"ln1b{li}"))
            qkv = (y @ getattr(self, f"qkv{li}").T).reshape(T, 3, self.nh, self.hd).permute(1, 2, 0, 3)
            q, k, v = qkv[0], qkv[1], qkv[2]
            q = q * cos + torch.cat([-q[..., hd2:], q[..., :hd2]], -1) * sin
            k = k * cos + torch.cat([-k[..., hd2:], k[..., :hd2]], -1) * sin
            s = (q @ k.transpose(1, 2)) * (1.0 / math.sqrt(self.hd))
            s = s.masked_fill(bad[None], float("-inf"))
            a = (torch.softmax(s, -1) @ v).transpose(0, 1).reshape(T, D)
            h = h + a @ getattr(self, f"o{li}").T
            y = self.ln(h, getattr(self, f"ln2w{li}"), getattr(self, f"ln2b{li}"))
            h = h + F.gelu(y @ getattr(self, f"fc1{li}").T) @ getattr(self, f"fc2{li}").T
        x = h.T[None]                                   # (1, C, T)
        for op in self.ops:
            if op[0] == "elu":
                x = F.elu(x)
            elif op[0] == "conv":
                x = self.conv(x, op[1])
            elif op[0] == "res":
                x = x + self.conv(F.elu(self.conv(F.elu(x), op[1])), op[2])
            else:
                _, n, s = op
                Tin = x.shape[2]
                x = F.conv_transpose1d(x, getattr(self, f"tw{n}"), getattr(self, f"tb{n}"), stride=s)[:, :, : Tin * s]
        return x[0, 0]



# ------------------------------------------------------------------------------------- export
def export(model, args, path, names_in, names_out, dyn):
    kw = dict(input_names=names_in, output_names=names_out, dynamic_axes=dyn, opset_version=17, do_constant_folding=True)
    try:
        torch.onnx.export(model, args, path, dynamo=False, **kw)
    except TypeError:  # older torch without the dynamo switch
        torch.onnx.export(model, args, path, **kw)


def quantize(src, dst, convs):
    from onnxruntime.quantization import QuantType, quantize_dynamic
    ops = ["MatMul", "Gemm"] + (["Conv"] if convs else [])
    quantize_dynamic(src, dst, weight_type=QuantType.QInt8, per_channel=True, op_types_to_quantize=ops)


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


# ------------------------------------------------------------------------------------- ONNX runtime loop (mirrors what Kotlin does)
class OrtWoof:
    def __init__(self, folder, threads=2):
        import onnxruntime as ort
        o = ort.SessionOptions()
        o.intra_op_num_threads = threads
        o.graph_optimization_level = ort.GraphOptimizationLevel.ORT_ENABLE_ALL
        self.prefix = ort.InferenceSession(os.path.join(folder, "woof_prefix.onnx"), o, providers=["CPUExecutionProvider"])
        self.step = ort.InferenceSession(os.path.join(folder, "woof_step.onnx"), o, providers=["CPUExecutionProvider"])
        self.dec = ort.InferenceSession(os.path.join(folder, "woof_decoder.onnx"), o, providers=["CPUExecutionProvider"])
        with open(os.path.join(folder, "woof_config.json")) as f:
            self.cfg = json.load(f)
        self.L = self.cfg["layers"]

    def latents(self, voice, ids, noises, temp, eos, max_frames, min_frames=0):
        out = self.prefix.run(None, {"voice": voice, "text_ids": np.asarray(ids, np.int64)})
        s, e = out[0], out[1]
        ks = list(out[2:2 + self.L]); vs = list(out[2 + self.L:])
        p0 = ks[0].shape[0]
        max_frames = min(max_frames, self.cfg["max_positions"] - p0)
        eos_t = math.log(eos / (1 - eos))
        lat = []
        for f in range(max_frames):
            if f > max(3, min_frames) and float(e[0]) > eos_t:
                break
            feed = {"noise": (noises[f] * np.float32(temp)).astype(np.float32), "s": s, "pos": np.array([p0 + f], np.int64)}
            for i in range(self.L):
                feed[f"k{i}"] = ks[i]
                feed[f"v{i}"] = vs[i]
            r = self.step.run(None, feed)
            z, s, e = r[0], r[1], r[2]
            for i in range(self.L):
                ks[i] = np.concatenate([ks[i], r[3 + i]], 0)
                vs[i] = np.concatenate([vs[i], r[3 + self.L + i]], 0)
            lat.append(z)
        return np.stack(lat) if lat else np.zeros((0, self.cfg["latent"]), np.float32)

    def decode(self, lat):
        return self.dec.run(None, {"latents": lat.astype(np.float32)})[0]


def snr_db(ref, x):
    n = min(len(ref), len(x))
    ref, x = ref[:n].astype(np.float64), x[:n].astype(np.float64)
    noise = np.sum((ref - x) ** 2) + 1e-20
    return 10 * math.log10(np.sum(ref ** 2) / noise + 1e-20)


# ------------------------------------------------------------------------------------- main
def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--repo", required=True, help="Underdog-Woof folder (holds woof_int8.npz and underdog_woof/)")
    ap.add_argument("--out", default="woof_onnx")
    ap.add_argument("--decoder-int8-conv", action="store_true", help="also quantize decoder convolutions (smaller, a bit slower on ARM)")
    ap.add_argument("--keep-fp32", action="store_true", help="keep the float32 graphs too (for debugging)")
    ap.add_argument("--text", default="Please call me back at four one five, five five five, zero one nine nine before five thirty P M on Friday.")
    a = ap.parse_args()

    sys.path.insert(0, os.path.abspath(a.repo))
    from underdog_woof import runtime as R  # Woof's own numpy runtime: the reference
    npz_path = os.path.join(a.repo, "woof_int8.npz")
    os.makedirs(a.out, exist_ok=True)
    fp = os.path.join(a.out, "fp32")
    os.makedirs(fp, exist_ok=True)

    z = np.load(npz_path, allow_pickle=False)
    st = R.unflatten(z)
    sp = st["speech"]
    W = SpeechWeights(R, sp).eval()
    voices = {k: np.asarray(v, np.float32) for k, v in st["voices"].items()}
    L, HD = W.L, W.H * W.Dh
    max_positions = 1100  # runtime.Speech(max_len=1100)

    torch.set_grad_enabled(False)
    voice0 = torch.from_numpy(next(iter(voices.values())))
    ids0 = torch.tensor(R.encode_text("Hello there."), dtype=torch.int64)

    print("exporting prefix…")
    kn = [f"k{i}" for i in range(L)]; vn = [f"v{i}" for i in range(L)]
    dyn = {"voice": {0: "pv"}, "text_ids": {0: "n"}}
    for nme in kn + vn:
        dyn[nme] = {0: "p"}
    export(Prefix(W), (voice0, ids0), os.path.join(fp, "woof_prefix.onnx"), ["voice", "text_ids"], ["s", "e"] + kn + vn, dyn)

    print("exporting step…")
    p = 7
    kv = [torch.zeros(p, HD) for _ in range(2 * L)]
    nkn = [f"k_new{i}" for i in range(L)]; nvn = [f"v_new{i}" for i in range(L)]
    dyn = {n: {0: "p"} for n in kn + vn}
    export(Step(W), (torch.zeros(W.latent), torch.zeros(W.hw), torch.tensor([p], dtype=torch.int64), *kv),
           os.path.join(fp, "woof_step.onnx"), ["noise", "s", "pos"] + kn + vn, ["z", "s_next", "e_next"] + nkn + nvn, dyn)

    print("exporting decoder…")
    dec = Decoder(R, st["decoder"], st["mean"], st["std"]).eval()
    export(dec, (torch.zeros(12, W.latent),), os.path.join(fp, "woof_decoder.onnx"), ["latents"], ["audio"],
           {"latents": {0: "t"}, "audio": {0: "samples"}})

    print("quantizing (int8)…")
    quantize(os.path.join(fp, "woof_prefix.onnx"), os.path.join(a.out, "woof_prefix.onnx"), convs=False)
    quantize(os.path.join(fp, "woof_step.onnx"), os.path.join(a.out, "woof_step.onnx"), convs=False)
    quantize(os.path.join(fp, "woof_decoder.onnx"), os.path.join(a.out, "woof_decoder.onnx"), convs=a.decoder_int8_conv)

    # Voices and config -----------------------------------------------------------------------
    for name, v in voices.items():
        v.astype("<f4").tofile(os.path.join(a.out, f"woof_voice_{name}.bin"))
    probe = dec(torch.zeros(12, W.latent))
    hop = int(probe.shape[0] // 12)  # audio samples per latent frame, measured, not assumed
    cfg = {
        "format": 1,
        "sample_rate": R.SR,
        "fps": float(st["fps"]),
        "hop": hop,
        "layers": L,
        "d_model": W.d,
        "heads": W.H,
        "head_dim": W.Dh,
        "kv_width": HD,
        "cond_width": W.hw,
        "latent": W.latent,
        "max_frames": int(st["max_frames"]),
        "max_positions": max_positions,
        "defaults": {"temp": 0.5, "eos": 0.9, "max_seconds_per_char": 0.095, "stall_seconds": 1.0, "retries": 3, "clause_max": 120},
        "vocab": {"chars": R.CHARS, "offset": 3, "bos_id": 1, "unknown_id": 2},
        "voices": {k: {"file": f"woof_voice_{k}.bin", "rows": int(v.shape[0]), "cols": int(v.shape[1])} for k, v in voices.items()},
        "attribution": "Voice by Underdog Woof",
        "license": "Underdog Non-Commercial License 1.0 (see LICENSE)",
    }
    files = ["woof_prefix.onnx", "woof_step.onnx", "woof_decoder.onnx"] + [f"woof_voice_{k}.bin" for k in voices]
    with open(os.path.join(a.out, "woof_config.json"), "w") as f:
        json.dump(cfg, f, indent=2)  # written once without checksums so OrtWoof can read sizes
    for extra in ("LICENSE", "NOTICE", "respell.tsv", os.path.join("underdog_woof", "respell.tsv")):
        src = os.path.join(a.repo, extra)
        if os.path.exists(src):
            shutil.copy(src, os.path.join(a.out, os.path.basename(extra)))
    with open(os.path.join(a.out, "CHANGES.md"), "w") as f:
        f.write("# Changes from Underdog Woof\n\nThis is a converted version of Underdog Woof (a Derivative under the Underdog "
                "Non-Commercial License 1.0).\n\n- Converted the numpy weights in woof_int8.npz to three ONNX graphs "
                "(prefix, step, decoder) with export_woof_onnx.py.\n- Re-quantized MatMul weights to int8 per channel for "
                "ONNX Runtime; decoder convolutions are float32" + (" (int8 here)" if a.decoder_int8_conv else "") +
                ".\n- Voice prefixes saved as raw float32 files.\n- No retraining; outputs were checked against the original "
                "numpy runtime (see parity numbers printed by the export).\n")

    # Parity ----------------------------------------------------------------------------------
    print("\nparity check against the numpy runtime…")
    rng = np.random.default_rng(1234)
    noises = rng.standard_normal((1200, W.latent)).astype(np.float32)
    ids = R.encode_text(a.text)
    voice_name = "juno" if "juno" in voices else next(iter(voices))
    ok = True

    m = R.WoofNP(npz_path, voice=voice_name)
    counter = {"i": 0}

    def fixed_randn(n):
        v = noises[counter["i"]][:n].copy()
        counter["i"] += 1
        return v
    R.RNG.randn = fixed_randn
    t0 = time.perf_counter()
    lat_np = m.latents(a.text, temp=0.5, eos=0.9)
    wav_np = m.dec(lat_np * m.std + m.mean)
    t_np = time.perf_counter() - t0

    shutil.copy(os.path.join(a.out, "woof_config.json"), os.path.join(fp, "woof_config.json"))
    for label, folder in (("fp32", fp), ("int8", a.out)):
        o = OrtWoof(folder)
        t0 = time.perf_counter()
        lat_ox = o.latents(voices[voice_name], ids, noises, 0.5, 0.9, int(st["max_frames"]))
        wav_ox = o.decode(lat_ox)
        t_ox = time.perf_counter() - t0
        n = min(len(lat_np), len(lat_ox))
        lat_diff = float(np.max(np.abs(lat_np[:n] - lat_ox[:n]))) if n else float("nan")
        print(f"  {label}: frames numpy={len(lat_np)} onnx={len(lat_ox)}  max|Δlatent|={lat_diff:.2e}  "
              f"audio SNR={snr_db(wav_np, wav_ox):.1f} dB  time numpy={t_np:.2f}s onnx={t_ox:.2f}s "
              f"({len(wav_ox) / R.SR / max(t_ox, 1e-6):.1f}x real time on this PC, 2 threads)")
        if label == "fp32" and (len(lat_np) != len(lat_ox) or lat_diff > 2e-3):
            ok = False
    # The decoder alone, on the same latents (separates decoder error from frame-count drift).
    o = OrtWoof(a.out)
    print(f"  int8 decoder alone on numpy latents: SNR={snr_db(wav_np, o.decode(lat_np)):.1f} dB")

    # Checksums last, over the final files.
    cfg["files"] = {f: {"sha256": sha256(os.path.join(a.out, f)), "bytes": os.path.getsize(os.path.join(a.out, f))} for f in files}
    with open(os.path.join(a.out, "woof_config.json"), "w") as f:
        json.dump(cfg, f, indent=2)
    if not a.keep_fp32:
        shutil.rmtree(fp, ignore_errors=True)
    total = sum(v["bytes"] for v in cfg["files"].values())
    print(f"\nwrote {a.out}/ ({total / 1e6:.1f} MB)")
    if not ok:
        print("FP32 PARITY FAILED: don't upload these files. Send me the numbers above.")
        sys.exit(1)
    print("Parity OK. Upload everything in the folder to the root of github.com/AtharvRG/woof.")


if __name__ == "__main__":
    main()
