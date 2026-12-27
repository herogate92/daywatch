# 하루지기 (Daywatch) · Android & Galaxy Watch (Wear OS)

내 손목에서 하루를 곁에 두고 지켜보는 온디바이스 AI 기록 지킴이입니다. [DayHack](https://dayhack.jocoding.io/ko/#how)에서 영감을 받은 핵심 경험을 **Android 스마트폰(`:app`)** 과 **갤럭시 워치 / Wear OS(`:wear`)** 용 네이티브 Kotlin + Jetpack Compose 프로젝트로 구현했습니다.

> **개발 중인 개인 프로젝트입니다.** 갤럭시 S25와 갤럭시 워치8에서만 확인했습니다. DayHack과는 관계없는 별도 프로젝트입니다.

## 모듈 구성

- **`:wear` (Galaxy Watch / Wear OS 3+, minSdk 30)**
  - `WatchRecordingService` + `WatchAudioRecorder`: 16kHz 모노 포그라운드 마이크 녹음 및 실시간 VAD(주변이 조용할 때 자동 휴식 + Pre-roll 버퍼)
  - `WatchHealthMonitor`: 손목 미착용 감지(`TYPE_LOW_LATENCY_OFFBODY_DETECT`) 및 심박수 읽기 전용 컨텍스트
  - `WatchSyncManager`: 블루투스 연결이 끊겨도 워치 내부(`pending_chunks/`)에 보관 후 재연결 시 `ChannelClient`로 자동 전송 & ACK 확인 후 삭제
  - `DaywatchTileService`: 워치 타일에서 한 번의 탭으로 바로 녹음 화면 실행
- **`:app` (Android 스마트폰 컴패니언, minSdk 26)**
  - **정리 (Home)**: 워치 원격 시작/일시정지/종료, 폰 테스트 녹음, 시간대별로 묶은 하루 타임라인
  - **기록 (Recordings)**: 대화별 AI 제목/요약/문장 단위 타임스탬프 목록 및 문장 탭 시 해당 위치 오디오 즉시 재생
  - **질문 (Ask)**: 오늘/이번 주/전체 범위 필터와 근거 문장·오디오 재생이 연결된 질의응답
  - **노트 (Notes)**: 핵심 요약 및 체크 가능한 할 일 목록
  - **MCP 연결**: 같은 Wi-Fi에서 읽기 전용(`search`, `read_transcript`, `read_note`, `list_todos`, `daily_summary`)으로만 동작하는 로컬 HTTPS+Bearer 서버. PC는 앱에 표시된 인증서 지문으로 폰을 확인
  - **개인정보 및 처리 방식**: 기본은 온디바이스(`이 폰에서`), 설정에서 OpenAI / DeepInfra 호환 API를 선택적으로 연결 가능, 녹음 보관 기간 설정 지원
- **`:shared`**: 워치-폰 Wear Data Layer 프로토콜, RIFF WAV/dBFS 공용 유틸리티, AAC 변환기
- **`mcp-bridge/daywatch-mcp-bridge.mjs`**: Claude Code / Cursor / Codex 등에서 연결할 수 있는 Node 18+ stdio MCP 브리지

## 빌드 방법

```bash
./gradlew :app:assembleDebug :wear:assembleDebug
./gradlew testDebugUnitTest
```

## 라이선스

이 프로젝트의 코드에는 아직 공개 라이선스를 정하지 않았습니다. 포함된 다른 프로젝트의 파일은 각자의 라이선스를 따르며, [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)에 정리했습니다.
