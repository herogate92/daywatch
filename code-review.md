# 코드 리뷰 결과 (2순위 작업 전 전체 점검)

- **리뷰 일시**: 2026-12-26 (2순위 구현 직전 기준)
- **점검 범위**: `:shared`, `:wear`, `:app`, `mcp-bridge`
- **반영 상태**: 발견된 13개 항목 모두 코드 반영 및 빌드/단위 테스트 검증 완료
- **참고**: 리뷰 이후 하루지기(Daywatch)로 이름이 바뀌어, 아래 경로와 클래스명은 현재 이름으로 고쳐 적음

---

## 요약

실제 동작에는 큰 무리가 없었으나, **2순위(DB 확장·임베딩·브리핑 카드)** 를 얹기 전에 안정성·성능·보안 리스크를 먼저 정리하기 위해 전체 코드베이스를 점검했습니다.

| 심각도 | 건수 | 상태 |
| --- | :---: | --- |
| 높음 (안정성 · 데이터 유실/중복 · 보안) | 4 | 전체 해결 |
| 중간 (성능 · 메모리 · 정확도) | 5 | 전체 해결 |
| 낮음 (호환성 · 코드 정리) | 4 | 전체 해결 |

---

## 1. 높음 (안정성 · 데이터 유실/중복 · 보안)

1. **[해결됨] 워치 오디오 중복 전송 및 동기화 경합**
   - 대상: `wear/src/main/kotlin/io/daywatch/app/wear/sync/WatchSyncManager.kt`
   - 문제: `syncAllPending()`이 청크를 스트리밍한 뒤 폰의 `PATH_AUDIO_ACK`를 기다리지 않고 종료되며, 동시 실행을 막는 `Mutex`도 없어 녹음 종료 직후 `CMD_PING`이나 `WorkManager`가 겹치면 같은 `.wav` 청크가 중복 전송될 수 있음.
   - 조치: `syncMutex`, `inFlightSentAtMs`(45초 TTL) 중복 전송 차단, `ExistingWorkPolicy.KEEP`, `markAcked()` 시 상태 정리 추가.

2. **[해결됨] 워치 서비스 `START_STICKY` 재시작 시 WakeLock 누수 및 종료 경합**
   - 대상: `wear/src/main/kotlin/io/daywatch/app/wear/service/WatchRecordingService.kt`, `wear/src/main/kotlin/io/daywatch/app/wear/audio/WatchAudioRecorder.kt`
   - 문제: `onStartCommand`가 `START_STICKY`를 반환해 시스템에 의해 `intent == null`로 재시작되면 녹음 없이 서비스가 남을 수 있으며, `stopSession()`이 `recordJob?.cancel()` 직후 `finally`의 WAV 마무리를 기다리지 않아 즉시 재시작 시 경쟁 조건이 생길 수 있음.
   - 조치: `START_NOT_STICKY`로 변경 및 `intent == null` 시 안전 종료/WakeLock 해제. `WatchAudioRecorder.startSession()`에서 이전 캡처 루프(`prev?.join()`) 종료 대기 후 새 세션 시작.

3. **[해결됨] MCP 서버가 화면 이탈·백그라운드 전환 후에도 열려 있음**
   - 대상: `app/src/main/kotlin/io/daywatch/app/ui/DaywatchViewModel.kt`, `app/src/main/kotlin/io/daywatch/app/MainActivity.kt`
   - 문제: `McpConnectScreen`을 벗어나거나 앱이 백그라운드로 내려가도 `mcpServer.stop()`이 호출되지 않아 *"연결 화면을 켜 둔 동안만 접근 가능"* 보안 원칙과 어긋남.
   - 조치: `MainActivity.kt`에서 `subRoute` 이탈 및 `Lifecycle.Event.ON_STOP` 시 MCP 서버 자동 종료 처리.

4. **[해결됨] Room DB 마이그레이션 전략 미설정**
   - 대상: `app/src/main/kotlin/io/daywatch/app/data/db/DaywatchDatabase.kt`
   - 문제: `version = 1`에 `Migration` / `AutoMigration` 설정이 없어 스키마 확장 시 기존 사용자 녹음 DB가 크래시함.
   - 조치: `version = 2`로 올리고 `daily_summaries`, `segment_embeddings` 테이블 및 인덱스를 생성하는 명시적 `MIGRATION_1_2` 추가.

---

## 2. 중간 (성능 · 메모리 · 정확도)

1. **[해결됨] `LocalSherpaSttEngine` WAV 파일 2회 중복 전체 읽기 및 `segmentByEnergy` 전체 적재**
   - 대상: `app/src/main/kotlin/io/daywatch/app/domain/local/LocalSherpaSttEngine.kt`, `app/src/main/kotlin/io/daywatch/app/domain/TranscriptionEngine.kt`
   - 문제: `transcribe()`와 `extractSpeechClips()`가 각각 `readWavMono16kFloats(wavFile)`를 호출해 전체 WAV를 힙에 두 번 올렸으며, `segmentByEnergy()`도 `wavFile.readBytes()`로 파일 전체를 메모리에 한 번에 적재함.
   - 조치: `extractSpeechClipsFromSamples(vadFile, samples)`로 단일 읽기 후 재사용하고, `segmentByEnergy()`는 `FileInputStream` 기반 스트리밍 읽기로 전환.

2. **[해결됨] 메인 스레드에서 `MediaPlayer.prepare()` 동기 호출**
   - 대상: `app/src/main/kotlin/io/daywatch/app/media/AudioClipPlayer.kt`
   - 문제: 문장 탭 시 UI 스레드에서 `prepare()`를 동기 호출해 큰 WAV 파일에서 버벅임(ANR 위험) 가능.
   - 조치: `prepareAsync()` 및 `prepared` 상태 가드로 전환.

3. **[해결됨] 질문(Ask) 조회 시 전체 세그먼트 무제한 로딩**
   - 대상: `app/src/main/kotlin/io/daywatch/app/ui/DaywatchViewModel.kt`, `app/src/main/kotlin/io/daywatch/app/data/db/DaywatchDao.kt`
   - 문제: `AskDateFilter.ALL` / `WEEK`에서 `getSegmentsSince(sinceMs)`가 `LIMIT` 없이 모든 문장을 메모리로 조회.
   - 조치: `LIMIT` 적용 및 `segment_embeddings` 기반 로컬 의미 검색(`LocalSemanticIndex`) 연동.

4. **[해결됨] 재정리(`AI로 다시 정리`) 시 완료 체크한 할 일 초기화**
   - 대상: `app/src/main/kotlin/io/daywatch/app/data/db/DaywatchDao.kt`, `app/src/main/kotlin/io/daywatch/app/domain/ProcessRecordingWorker.kt`
   - 문제: `insertConversation(REPLACE)`의 `FOREIGN KEY CASCADE`로 기존 `Note`와 체크된 `TodoItem`이 삭제 후 재생성됨.
   - 조치: `getTodosForConversation()`을 추가해 재정리 시 기존 완료된 할 일 상태를 보존하도록 수정.

5. **[해결됨] 로컬 LLM(`Gemma 4`) 전사 폴백 경로가 `Silero VAD` 미활용**
   - 대상: `app/src/main/kotlin/io/daywatch/app/domain/local/LocalLiteRtEngine.kt`
   - 문제: `silero_vad_v5.onnx`만 존재할 때도 VAD 구간을 쓰지 않고 무조건 25초 단위로 분할.
   - 조치: `sliceWavByVadOr25s()`를 추가해 `silero_vad_v5.onnx`가 있으면 VAD 구간을 재사용하도록 개선.

---

## 3. 낮음 (호환성 · 코드 정리)

1. **[해결됨] `daywatch-mcp-bridge.mjs`의 MCP `ping` 처리 누락**
   - 대상: `mcp-bridge/daywatch-mcp-bridge.mjs`
   - 문제: 엄격한 MCP 클라이언트가 `ping`을 보낼 때 `-32601 Method not found` 반환.
   - 조치: `ping` 요청 시 `{}` 응답 추가.

2. **[해결됨] `DaywatchMcpServer` 쿼리 스트링 미분리 (및 토큰 비교 보강)**
   - 대상: `app/src/main/kotlin/io/daywatch/app/mcp/DaywatchMcpServer.kt`
   - 문제: `requestLine[1]`에서 `?` 뒤 쿼리를 분리하지 않아 `/health?check=1` 같은 요청이 `404`가 됨.
   - 조치: 경로에서 `?query` 분리 및 `MessageDigest.isEqual` 상수 시간 Bearer 토큰 비교 적용.

3. **[해결됨] Gradle `jvmTarget` DSL deprecated 경고**
   - 대상: `app/build.gradle.kts`, `wear/build.gradle.kts`, `shared/build.gradle.kts`
   - 문제: Kotlin 2.2.21에서 기존 `kotlinOptions { jvmTarget }` 사용으로 빌드 경고 발생.
   - 조치: `kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }` DSL로 전환.

4. **[해결됨] `PhoneQuickRecorder` 메타 파일 미기록**
   - 대상: `app/src/main/kotlin/io/daywatch/app/audio/PhoneQuickRecorder.kt`
   - 문제: `.meta.json`을 저장하지 않아 앱 강제 종료 후 복구 시 정확한 시작 시각 추정이 덜 정밀함.
   - 조치: `.wav` 옆에 `$chunkId.meta.json`을 함께 기록하도록 수정.

---

## 검증 결과 (수정 반영 후)

- `:app:assembleDebug` 빌드 성공 (`BUILD SUCCESSFUL in 1m 32s`)
- `:app:testDebugUnitTest` (`IntelligenceEngineTest`): **6/6 통과** (실패 0, 오류 0)
- `:shared:testDebugUnitTest` (`SharedUtilsTest`): **3/3 통과** (실패 0, 오류 0)
- `node --check mcp-bridge/daywatch-mcp-bridge.mjs`: exit code `0`
- **실기기 미확인**: 작성 시점 기준 `adb devices`에 연결된 기기가 없어 S25/Watch8 설치 및 Room v1→v2 마이그레이션 실기기 확인은 대기 중.
