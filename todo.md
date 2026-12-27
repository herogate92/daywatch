# 하루지기 (Daywatch) Android & Galaxy Watch 고도화 TODO

영감을 받은 제품: [DayHack](https://dayhack.jocoding.io/ko/#how)

---

## 1. 현재 구현된 수준과 부족한 부분

### ① 워치 녹음 (`:wear` · Galaxy Watch8)
- **구현됨**: 포그라운드 마이크 녹음(`16kHz` 모노, 전송 전에 `AAC 32kbps` `.m4a`로 압축), dBFS 기반 무음 자동 휴식(VAD), 손목 미착용 감지(`TYPE_LOW_LATENCY_OFFBODY_DETECT`), 블루투스 단절 시 오프라인 큐잉 및 재연결 `ChannelClient` 전송, 워치 타일
- **부족한 부분**:
  - [x] `AAC/M4A` 압축 전송 적용 (워치8 측정: 3분 녹음 5.76MB → 0.73MB, 압축 5.0초). 압축에 실패하면 WAV로 보내고, 폰은 받은 크기가 맞을 때만 수신 완료를 보냄
  - [ ] Health Connect / 삼성 헬스(수면·움직임) 연동 기반 자동 휴식 ("잠들면 자동으로 쉬기")
  - [ ] 워치 페이스 컴플리케이션(Complication) 추가

### ② `01 기록` — 전사 품질 & 문장-녹음 싱크
- **구현됨**: 대화별 제목·요약·문장 목록 저장, 문장 탭 시 해당 `startMs`로 오디오 시크 재생, **전용 로컬 STT(`Whisper Small int8` + `Silero VAD v5`)** 및 `LiteRT-LM`(`Gemma 4 E2B`) 2단 파이프라인 지원
- **부족한 부분**:
  - [x] 경량 전용 로컬 한국어 STT(`Sherpa-ONNX` · `Whisper Small int8` + `Silero VAD v5`) 도입으로 전사 속도·정확도·발열 개선
  - [x] 실제 발화 구간 기반의 정밀 문장 타임스탬프 매핑 (`Silero VAD v5` 음성 구간별 `startMs`~`endMs` 매핑)
  - [ ] 화자 분리(나 / 상대방) 및 의미 전환 기반 대화 자동 분리·병합

### ③ `02 정리` — 홈 타임라인 & 브리핑
- **구현됨**: 날짜 선택 칩(`오늘`, 이전 날짜), 시간대(`오전 1시`, `오후 2시`) 그룹핑, 오늘 대화 수·시간·남은 할 일 통계, **`하루 돌아보기` 요약 카드**(`DailySummaryEntity` 저장 + 새로고침), **`요즘 소식` 7일 주제 브리핑 카드**
- **부족한 부분**:
  - [x] `하루 돌아보기(Daily Summary)` 자동 생성 카드 추가
  - [x] 최근 며칠간의 주제·근황을 묶어 보여주는 `요즘 소식` 카드 추가
  - [x] `요즘 소식` 주제에서 조사·어미와 의미 없는 단어 거르기 (`TopicExtractor`)
  - [ ] Health Connect(수면·걸음 수 등) 읽기 전용 컨텍스트로 타임라인 보강

### ④ `03 질문` — 검색 범위 & 의미 검색
- **구현됨**: `오늘` / `이번 주` / **`날짜 선택(캘린더)`** / `전체` 필터, **로컬 의미 벡터 검색(`segment_embeddings` + `LocalSemanticIndex`)** + 로컬 AI(`LiteRT-LM`) / 외부 LLM 답변, 근거 문장 & 오디오 바로 듣기
- **부족한 부분**:
  - [x] 특정 날짜/기간을 고르는 캘린더 날짜 선택기 추가
  - [x] 로컬 임베딩(`LocalSemanticIndex` 256차원 벡터 DB 캐싱 + 한국어 개념 클러스터 하이브리드) 기반 시맨틱(의미) 검색 도입
  - [ ] 대화형 멀티턴 후속 질문 히스토리 지원

### ⑤ `04 노트` — 편집 & 타 플랫폼 내보내기
- **구현됨**: 중요 대화 자동 노트(요약·핵심 포인트·체크 가능한 할 일 목록)
- **부족한 부분**:
  - [x] 할 일 직접 수정·추가·삭제, 남은 할 일 모아보기 (대화를 다시 정리해도 직접 쓴 할 일은 유지, DB v3)
  - [ ] 노트 제목·요약·핵심 직접 수정
  - [x] 할 일 내보내기 1단계: 공유 시트(마크다운), `.md` 파일 저장, 캘린더 일정 등록 화면 열기
  - [ ] MCP `list_todos` 읽기 전용 도구 추가
  - [ ] 할 일 외부 플랫폼 내보내기 2단계: `TodoItemEntity` 중복 전송 방지 컬럼(`exportedTargets`) + Notion / Todoist / Webhook(`Zapier`, `Make`, `n8n`, `Slack`) 연동

### ⑥ `MCP 연결`
- **구현됨**: 같은 Wi-Fi 읽기 전용 로컬 HTTP + Bearer 토큰 서버(`search`, `read_transcript`, `read_note`, `daily_summary`, 상수 시간 토큰 검증, 화면 이탈·백그라운드 자동 종료) 및 Node.js stdio 브리지(`mcp-bridge/daywatch-mcp-bridge.mjs`)
- **부족한 부분**:
  - [ ] 로컬 Wi-Fi 통신 암호화 (`TLS-PSK` 또는 자체 서명 HTTPS)
  - [x] MCP 연결 화면 이탈/화면 꺼짐 시 서버 자동 종료 처리
  - [ ] `daywatch-mcp-bridge` npm 패키지화 및 Claude Code / Cursor 실연결 E2E 테스트

### ⑦ 제품 마감 (UX · 안정성)
- [x] **전면 리브랜딩: `하루지기 (Daywatch)`** — `applicationId` `io.daywatch.app`
- [x] 리브랜딩 APK를 S25 + Watch8에 함께 설치하고 녹음 전송 확인 (2026-12-27, 폰→워치 시작 명령과 워치→폰 14.8초 WAV 전송·수신 확인)
- [x] Room v1→v2 마이그레이션 실기기 확인 (2026-12-27, S25에서 옛 앱의 DB를 옮겨 확인: 대화 6·문장 25·노트 4·할 일 6건이 변환 전과 동일)
- [x] 새 앱 전사·요약 실기기 확인 (2026-12-27, Whisper Small 전사 + Gemma 4 E2B 설정으로 요약·노트 생성)
- [x] 폰·워치 앱 아이콘 교체 (오로라색 음성 파형, 워치는 하루 궤도 추가 · 워치 화면 확인 완료)
- [x] 폰에서 새 아이콘과 옮긴 기록 표시·재생 확인
- [x] 폰에서 `요즘 소식` 주제와 노트 화면(할 일 수정·추가·삭제, 공유, 파일 저장, 캘린더) 확인
- [x] 대화 상세 화면에서 재생 바가 시스템 버튼에 가려 정지할 수 없던 문제 수정
- [x] 워치 실제 녹음의 압축·전송·전사·재생 확인 (2026-12-27, 16.4초 녹음 525KB → 68KB, 폰에서 소리 확인)
- [x] 로컬 AI 요약에 다른 나라 글자가 섞이면 최대 3번까지 다시 쓰기 (`KoreanOutput`, S25에서 러시아어가 섞인 첫 결과를 거르고 다시 쓴 것 확인)
- [x] 소스 공개 전 정리: 화면 문구와 예시 대화를 새로 쓰고, 포함된 라이브러리 고지 추가 ([`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md))
- [ ] 이 프로젝트 코드의 라이선스 결정
- [ ] 최초 실행 온보딩 플로우 (워치 앱 설치 확인·마이크/센서 권한·배터리 최적화 예외·로컬 AI 모델 안내)
- [ ] 백그라운드 전사/요약 진행률 실시간 배지 및 스켈레톤 로딩 UI

---

## 2. 현실적인 고도화 우선순위 (실행 순서)

### 1순위 · 전사 품질 & 로컬 파이프라인 분리 (체감 품질 직결)
- [x] 경량 전용 로컬 한국어 STT(`Sherpa-ONNX` · `Whisper Small int8` + `Silero VAD v5`) 도입
- [x] 문장별 정밀 타임스탬프 매핑 적용 (`Silero VAD v5` 구간별 매핑)
- [x] 전사는 전용 STT가 담당하고 `LiteRT-LM`(`Gemma 4` / `Qwen3`)은 요약·노트·질문만 맡는 2단 파이프라인 분리

### 2순위 · 홈(`정리`) & `질문` 핵심 완성도
- [x] `하루 돌아보기` & `요즘 소식` 브리핑 카드 구현
- [x] `질문` 임의 날짜 선택기 추가
- [x] 로컬 임베딩 기반 의미 검색 구축 (`Room v2` `segment_embeddings` + `LocalSemanticIndex`)

### 3순위 · 갤럭시 워치 실사용성
- [x] 워치 오디오 `AAC` 압축 전환
- [ ] Health Connect / 삼성 헬스 수면·걸음 수 연동 및 배터리 최적화 예외 안내
- [ ] 워치 페이스 컴플리케이션 추가

### 4순위 · 할 일 내보내기 & MCP 보안 마감
- [x] 할 일 편집 및 캘린더 / 마크다운 공유·저장
- [ ] Notion·Webhook 내보내기
- [ ] MCP `TLS-PSK` 또는 HTTPS 암호화 및 연결 화면 자동 종료
- [ ] 최초 실행 온보딩 플로우 완성

---

## 완료된 기반 작업 (Done)
- [x] `:shared` / `:app` / `:wear` 멀티모듈 Android + Wear OS 프로젝트 구축 및 디버그 APK 빌드
- [x] 갤럭시 S25(`SM-S931N`) 및 갤럭시 워치8(`SM-L320`) 실기기 설치·양방향 Data Layer 녹음 전송 연동 확인
- [x] `LiteRT-LM`(`litertlm-android:0.16.1`) 내장 + `Gemma 4 E2B` 로컬 AI 모델 다운로드·S25 실행 확인
- [x] 폰·워치 커스텀 적응형 아이콘 적용
- [x] 워치 수신 서비스 동기 처리 보완, 미처리 녹음 자동 복구, 홈 날짜 선택 칩 추가
- [x] 코드 리뷰 패치 (워치 중복 전송 `Mutex`, `START_STICKY` 해제, `AudioClipPlayer.prepareAsync`, `LocalSherpaSttEngine` 중복 WAV 읽기 제거, 스트리밍 `segmentByEnergy`, `Room v2` `MIGRATION_1_2`, 재정리 시 완료 할 일 보존, MCP 화면 이탈 자동 종료, `jvmTarget` DSL 정리)
