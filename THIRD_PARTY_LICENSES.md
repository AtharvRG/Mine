# Third-Party Licenses

This project incorporates components from the following third-party open source projects.
All distributed production dependencies are compatible with the GNU General Public License v3.0 (GPL-3.0-or-later) per [Blueprint 94](docs/blueprints/94-licensing.md). (`JUnit 4` under EPL-1.0 is test-only and is never packaged in release APKs.)

## Production Dependencies

| Component | Version | License | Link |
|---|---|---|---|
| **Kotlin Stdlib & Coroutines** (`kotlin-stdlib` 2.4.21, `kotlinx-coroutines-core` 1.9.0) | 2.4.21 / 1.9.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx.coroutines |
| **Kotlin Serialization** (`kotlinx-serialization-json`) | 1.7.3 | Apache-2.0 | https://github.com/Kotlin/kotlinx.serialization |
| **AndroidX Core KTX** (`androidx.core:core-ktx`) | 1.15.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/core |
| **AndroidX DocumentFile** (`androidx.documentfile:documentfile`) | 1.0.1 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/documentfile |
| **AndroidX Lifecycle** (`lifecycle-runtime-ktx`, `lifecycle-viewmodel-compose`, `lifecycle-runtime-compose`) | 2.8.6 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/lifecycle |
| **AndroidX Activity Compose** (`androidx.activity:activity-compose`) | 1.9.2 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/activity |
| **Jetpack Compose** (`androidx.compose.ui:ui`, `foundation`, `animation`, `material3`) | Compose BOM 2026.09.00 | Apache-2.0 | https://developer.android.com/jetpack/compose |
| **Phosphor Icons for Compose** (`com.adamglin:phosphor-icon`, wrapping Phosphor Icons) | 1.0.0 | MIT License | https://github.com/adamglin0/phosphor-icon |
| **AndroidX SQLite** (`androidx.sqlite:sqlite`) | 2.4.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/sqlite |
| **SQLCipher for Android** (`net.zetetic:sqlcipher-android`) | 4.19.1 | BSD-style / Zetetic License | https://www.zetetic.net/sqlcipher/ |
| **Bouncy Castle Cryptography** (`org.bouncycastle:bcprov-jdk18on`) | 1.78.1 | Bouncy Castle Licence (MIT-style) | https://www.bouncycastle.org/licence.html |
| **sherpa-onnx Android AAR** (`k2-fsa/sherpa-onnx`, repacked without duplicate `libonnxruntime.so`) | 2.0.1 | Apache-2.0 | https://github.com/k2-fsa/sherpa-onnx |
| **LiteRT-LM Android** (`com.google.ai.edge.litertlm:litertlm-android`) | 0.16.1 | Apache-2.0 | https://github.com/google-ai-edge/LiteRT-LM |
| **OkHttp HTTP Client** (`com.squareup.okhttp3:okhttp`) | 4.12.0 | Apache-2.0 | https://square.github.io/okhttp/ |
| **Microsoft ONNX Runtime Android** (`com.microsoft.onnxruntime:onnxruntime-android`) | 1.27.0 | MIT License | https://onnxruntime.ai/ |
| **Jsoup Java HTML Parser** (`org.jsoup:jsoup`) | 1.18.3 | MIT License | https://jsoup.org/ |

## Testing & Debug Dependencies

| Component | Version | License | Link |
|---|---|---|---|
| **JUnit 4** (`junit:junit`) | 4.13.2 | Eclipse Public License 1.0 (EPL-1.0) | https://junit.org/junit4/ |
| **Kotlinx Coroutines Test** (`org.jetbrains.kotlinx:kotlinx-coroutines-test`) | 1.9.0 | Apache-2.0 | https://github.com/Kotlin/kotlinx.coroutines |
| **AndroidX Test** (`ext:junit`, `runner`, `tracing`) | 1.2.1 / 1.6.2 / 1.2.0 | Apache-2.0 | https://developer.android.com/jetpack/androidx/releases/test |
| **Compose UI Test & Tooling** (`ui-test-junit4`, `ui-test-manifest`, `ui-tooling`) | BOM 2026.09.00 | Apache-2.0 | https://developer.android.com/jetpack/compose |

## Bundled Assets & Typefaces (`app/src/main/res/font/`)

These typeface files are proprietary creative assets bundled in `app/src/main/res/font/` under their respective font creators' copyright notices and are not covered by GPL-3.0-or-later:

| Asset | Foundry / Author | Copyright Notice (from OpenType metadata) | Link |
|---|---|---|---|
| **Novaform** (`novaform_regular`, `medium`, `semibold`, `bold`, `italic`, `medium_italic`) | Identity Letters / Moritz Kleinsorge | Copyright (c) 2026 by Moritz Kleinsorge / Identity Letters. All rights reserved. | https://www.identity-letters.com/ |
| **Tangeren Bold** (`tangeren_bold`) | Vadova Studio / Salsadilla Ariza | Copyright (c) 2025 by Vadova Studio. All rights reserved. | — |

## Models (downloaded, not distributed)

Per D-078 and [Blueprint 94](docs/blueprints/94-licensing.md), no model weights are committed to the repository or bundled in the APK. Users review each model's terms before downloading on-device via `ModelCatalog`:

| Model Pack (`ModelCatalog`) | License | Source / Terms Link |
|---|---|---|
| **Silero VAD** (`vad-silero`) | MIT | https://github.com/snakers4/silero-vad |
| **3D-Speaker CAM++** (`speaker-campplus-en`) | Apache-2.0 | https://github.com/modelscope/3D-Speaker/blob/main/LICENSE |
| **Zipformer English ASR** (`stt-zipformer-en`) | Apache-2.0 | https://github.com/k2-fsa/icefall/blob/master/LICENSE |
| **Kitten TTS** (`tts-kitten-nano`) | Apache-2.0 | https://huggingface.co/KittenML |
| **Kokoro TTS** (`tts-kokoro-int8`) | Apache-2.0 | https://huggingface.co/hexgrad/Kokoro-82M |
| **Underdog Woof TTS** (`tts-underdog-woof`, attribution required: `"Voice by Underdog Woof"`, link to `underdog.ai`) | Underdog Non-Commercial 1.0 | https://huggingface.co/ConwayResearch/Underdog-Woof |
| **IBM Granite Embedding R2 (Small & Base)** (`embed-granite-small-r2`, `embed-granite-r2`) | Apache-2.0 | https://huggingface.co/ibm-granite/granite-embedding-small-english-r2 |
| **all-MiniLM-L6-v2** (`embed-minilm-l6`) | Apache-2.0 | https://huggingface.co/sentence-transformers/all-MiniLM-L6-v2 |
| **BGE small English v1.5** (`embed-bge-small-en`) | MIT | https://huggingface.co/BAAI/bge-small-en-v1.5 |
| **Qwen2.5 1.5B / 0.5B Instruct** (`llm-qwen2.5-1.5b`, `llm-qwen2.5-0.5b`) | Apache-2.0 | https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct/blob/main/LICENSE |
| **DeepSeek R1 Distill Qwen 1.5B** (`llm-deepseek-r1-qwen-1.5b`) | MIT | https://huggingface.co/deepseek-ai/DeepSeek-R1-Distill-Qwen-1.5B |
| **Phi-4 mini instruct** (`llm-phi-4-mini`) | MIT | https://huggingface.co/microsoft/Phi-4-mini-instruct |
| **Gemma 3 1B / EmbeddingGemma 2 / Gemma 2B IT** (`llm-gemma3-1b` or manual sideload) | Gemma Terms of Use | https://ai.google.dev/gemma/terms |
| **IBM Granite 3.3 2B Instruct** (`llm-granite`) | Apache-2.0 | https://huggingface.co/ibm-granite |

## License Texts & Attributions

### SQLCipher Attribution Notice
Copyright (c) 2008-2024, ZETETIC LLC  
All rights reserved.

Redistribution and use in source and binary forms, with or without modification, are permitted provided that the following conditions are met:
* Redistributions of source code must retain the above copyright notice, this list of conditions and the following disclaimer.
* Redistributions in binary form must reproduce the above copyright notice, this list of conditions and the following disclaimer in the documentation and/or other materials provided with the distribution.
* Neither the name of the ZETETIC LLC nor the names of its contributors may be used to endorse or promote products derived from this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY ZETETIC LLC ''AS IS'' AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED. IN NO EVENT SHALL ZETETIC LLC BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.

### Bouncy Castle Licence
Copyright (c) 2000-2024 The Legion of the Bouncy Castle Inc. (https://www.bouncycastle.org)

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

### Jsoup MIT License
Copyright (c) 2009-2024 Jonathan Hedley (https://jsoup.org/)

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.

### Microsoft ONNX Runtime & Phosphor Icons MIT Notices
- **Microsoft ONNX Runtime Android** (`com.microsoft.onnxruntime:onnxruntime-android:1.27.0`): Copyright (c) Microsoft Corporation. Licensed under the MIT License (same terms as above).
- **Phosphor Icons for Compose** (`com.adamglin:phosphor-icon:1.0.0`) & **Phosphor Icons**: Copyright (c) adamglin / Phosphor Icons contributors. Licensed under the MIT License (same terms as above).

### Apache License 2.0 Components
Kotlin Coroutines / Serialization, AndroidX / Jetpack Compose / Lifecycle / DocumentFile / SQLite / Test libraries, OkHttp, `k2-fsa/sherpa-onnx`, and Google `LiteRT-LM` (which also bundles its upstream transitive attribution file `THIRD_PARTY_NOTICE.txt` inside the AAR) are licensed under the Apache License, Version 2.0 (<https://www.apache.org/licenses/LICENSE-2.0>).

Licensed under the Apache License, Version 2.0 (the "License"); you may not use these components except in compliance with the License. Unless required by applicable law or agreed to in writing, software distributed under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the License for the specific language governing permissions and limitations under the License.

### Eclipse Public License 1.0 (EPL-1.0)
JUnit 4 (`junit:junit:4.13.2`, test-only dependency) is licensed under the Eclipse Public License 1.0 (<https://www.eclipse.org/legal/epl-v10.html>).
