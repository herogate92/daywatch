# 제3자 라이브러리 고지 (Third-Party Notices)

이 저장소에는 다른 프로젝트가 만든 아래 파일이 들어 있습니다. 라이선스 원문은 [`licenses/`](licenses/) 폴더에 있습니다.

## `app/libs/sherpa-onnx-2.0.4.aar`

[k2-fsa/sherpa-onnx v2.0.4](https://github.com/k2-fsa/sherpa-onnx/releases/tag/v2.0.4) 공식 배포 파일이며 수정하지 않았습니다.
SHA-256: `1a0408dd0b315e20c2f7a340476c56e5581e923f44e0dc38e9f7750640905efc`

이 파일 안에는 다음 구성 요소가 컴파일된 형태로 포함되어 있습니다.

| 구성 요소 | 버전 | 라이선스 | 원문 |
|---|---|---|---|
| [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) | 2.0.4 | Apache-2.0 | [Apache-2.0.txt](licenses/Apache-2.0.txt) |
| [ONNX Runtime](https://github.com/microsoft/onnxruntime) | 1.28.2 | MIT | [LICENSE](licenses/onnxruntime-LICENSE.txt), [포함된 라이브러리 고지](licenses/onnxruntime-ThirdPartyNotices.txt) |
| [kaldi-decoder](https://github.com/k2-fsa/kaldi-decoder) | 0.6.5 | Apache-2.0 | [Apache-2.0.txt](licenses/Apache-2.0.txt) |
| [kaldi-native-fbank](https://github.com/csukuangfj/kaldi-native-fbank) | 1.23.3 | Apache-2.0 | [Apache-2.0.txt](licenses/Apache-2.0.txt) |
| [kaldi-hmm-gmm](https://github.com/csukuangfj/kaldi-hmm-gmm) | 1.4.0 | Apache-2.0 | [kaldi-COPYING.txt](licenses/kaldi-COPYING.txt) |
| [kaldi_native_io](https://github.com/csukuangfj/kaldi_native_io) | 1.23.2 | Apache-2.0 | [kaldi-COPYING.txt](licenses/kaldi-COPYING.txt) |
| [kaldifst](https://github.com/k2-fsa/kaldifst) | 1.9.2 | Apache-2.0 | [kaldi-COPYING.txt](licenses/kaldi-COPYING.txt) |
| [OpenFst](https://github.com/csukuangfj/openfst) | 1.8.5 | Apache-2.0 | [openfst-COPYING.txt](licenses/openfst-COPYING.txt) |
| [simple-sentencepiece](https://github.com/pkufool/simple-sentencepiece) | 0.7 | Apache-2.0 | [LICENSE](licenses/simple-sentencepiece-LICENSE.txt) |
| [JSON for Modern C++](https://github.com/nlohmann/json) | 3.12.0 | MIT | [LICENSE.MIT](licenses/nlohmann-json-LICENSE.MIT.txt) |
| [hclust-cpp](https://github.com/csukuangfj/hclust-cpp) | 2026-02-25 | BSD-2-Clause | [LICENSE](licenses/hclust-cpp-LICENSE.txt) |
| [Eigen](https://gitlab.com/libeigen/eigen) | 5.0.1 | MPL-2.0 | [COPYING.MPL2](licenses/eigen-COPYING.MPL2.txt) |

Eigen의 소스 코드는 <https://gitlab.com/libeigen/eigen/-/tree/5.0.1>에서 받을 수 있습니다.

## `gradle/wrapper/gradle-wrapper.jar`, `gradlew`, `gradlew.bat`

[Gradle](https://github.com/gradle/gradle) Wrapper이며 Apache-2.0 라이선스입니다. 원문: [Apache-2.0.txt](licenses/Apache-2.0.txt)

## 저장소에 들어 있지 않은 것

- AndroidX, Jetpack Compose, Kotlin, LiteRT-LM 등 Gradle이 빌드할 때 내려받는 라이브러리는 각 프로젝트의 라이선스를 따릅니다.
- AI 모델(Whisper, Silero VAD, Gemma 등)은 앱에서 따로 내려받으며, 각 모델의 라이선스와 이용 약관을 따릅니다.
