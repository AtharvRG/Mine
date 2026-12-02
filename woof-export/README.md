# Woof → ONNX for Mine

## Run it (on your PC, once)

```bash
pip install torch onnx onnxruntime numpy
hf download ConwayResearch/Underdog-Woof --local-dir Underdog-Woof
python export_woof_onnx.py --repo Underdog-Woof --out woof_onnx
```

It exports, quantizes, then runs the **same text with the same random noise** through Woof's
original numpy runtime and through the ONNX graphs, and prints:

- frame counts (they must match for fp32),
- the largest latent difference (fp32 should be around 1e-5 to 1e-4),
- audio SNR for the int8 build (above ~30 dB is inaudible; above 20 dB is fine for speech),
- speed on your PC.

If the fp32 check fails, it exits with an error. Don't upload then; send me the printed numbers.

## Upload

Put everything in `woof_onnx/` in the **root** of `github.com/AtharvRG/woof`:

```
woof_prefix.onnx  woof_step.onnx  woof_decoder.onnx
woof_voice_juno.bin  woof_voice_mira.bin  woof_config.json
LICENSE  NOTICE  CHANGES.md  (respell.tsv, if the Woof repo has it)
```

Files over 100 MB need Git LFS, which breaks raw download links. These should all be well under
that. If one isn't, attach it to a GitHub Release instead and tell me.

## Licence (required, not optional)

Woof is non-commercial, with credit. Hosting the converted files makes you a distributor of a
Derivative, so the licence requires:

- `LICENSE` and `NOTICE` unchanged next to the files (the script copies them);
- saying what changed (the script writes `CHANGES.md`);
- "Voice by Underdog Woof" with a link to underdog.ai wherever the voice is used. Mine shows this
  on the Models screen and in About.

## Why three files, not one `woof.onnx`

Woof makes audio one 80 ms frame at a time, and each frame reads a growing memory of everything
before it. That loop runs in Kotlin:

1. `prefix` reads voice + text once.
2. `step` runs once per frame, with the memory passed in and only the new row passed out, so there
   are no big copies.
3. `decoder` turns the whole sentence's frames into audio.

This is the standard, fast shape for this kind of model on a phone.
