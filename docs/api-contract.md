# 캠퍼스 환경 펫 핵심 API 및 데이터 형식

2팀 · Android Java · 구현 계약 v1.5.1-r6.3.3 · 2026-12-11

## 01  팀원별 연결 지점

학생이 수집한 환경 측정값과 체감 피드백을 같은 지점에서 비교해 점검 후보를 찾는다. 우왕이의 먹이·성장은 수집과 피드백 참여에 대한 보상이다. 이 문서는 수업 서버에 보내는 실제 HTTP 요청과, Android 앱에서 팀 관리형 DB를 호출할 때 공유할 데이터 형식을 정한다.

| 담당 | 구현 범위 | 다른 담당자와 주고받는 값 |
|---|---|---|
| ① 정운형 · 모바일 UI·BLE 수집 | 실제 BLE 수집·권한·재시도와 앱 화면 전체를 구현한다. 지도, 우왕이, 랭킹, 피드백 작성·게시판과 현장 의뢰를 표시한다. | 폰 GPS·실제 광고를 ⑤에 전달하고, ③의 조회·저장 결과와 ⑤의 펫 표현·보상을 표시한다. §03~12 |
| ② 이승찬 · 테스터·코스튬 이미지 제작 | 코스튬 이미지 리소스를 ①에 전달하고 실제 기기와 테스트 저장소에서 수집·지도·게시판·현장 의뢰·보상·랭킹의 통합 동작을 검증한다. | §13 재현 조건·기대값·실제 결과를 구현 담당자와 팀장에게 전달한다. |
| ③ 곽예찬 · 백엔드·DB·API | 수업 HTTP API 연동, 팀 DB 조회, 피드백과 근거 연결·보상 저장을 구현한다. | ⑤의 판정·보상 규칙을 저장 경로에 연결한다. 14일 지점·시간대별 응답 수를 SQL에서 계산하고, ①에 게시판·의뢰·제출 결과를 제공한다. §03·05~12·14 |
| ④ 김용민 · 코드 배정 없음 | 주 담당 구현 RID 0개. | 전처리·분석 코드의 구현과 인계는 ⑤ 권기찬이 맡는다. |
| ⑤ 권기찬 · 팀장·전처리·분석·캐릭터·보상 | 패킷과 유효값, GPS 거리 기반 기여 후보, 음영지역·할당량·피드백 근거를 판정한다. 의뢰 대상·점검 후보, 펫 표현·성장·보상·코스튬·휘장을 구현하고 통합을 조율한다. | ①의 수신값과 ③의 분석 입력·공식 응답 수로 Java 분석 결과를 만들고, ③에 저장·보상 규칙과 ①에 표시할 값을 제공한다. §04·06·07·09~12·14 |

**새 저장소에서의 사용법.** Markdown 원본을 `docs/api-contract.md`로 두고 DTO(모듈 간 데이터 객체)와 메서드 이름을 공유한다. PDF는 이 원본에서 생성한다. API 1·2·5는 수업 서버의 HTTP API다. `registerUser`, `commitCollection` 등은 팀 DB 접근 모듈의 메서드로, Firebase나 Supabase 선택과 관계없이 같은 입출력을 쓴다.

**근거 문서.** 2팀 요구사항 명세서 통합수정본과 시스템 아키텍처 수정본, 센서 공용 API v4, 12주차 설계 자료 35쪽. 공용 API의 키와 타입은 원문을 따른다. 팀 내부 필드명·열거값·오류 코드는 이번 계약에서 정했다. 예시 데이터는 모두 문서 검증용이다.

## 02  공통 타입과 식별자

팀 내부 키는 `camelCase`를 쓴다. 아래 형식에서 `T?`는 값이 없으면 JSON `null`, `T[]`는 배열, `Int`는 정수, `Long`은 64비트 정수, `Num`은 실수 허용, `Id`는 UUID 문자열이다. 표에서 묶어 쓴 필드는 각각 별도 키다. 명시한 nullable 키도 응답에 포함한다. 화면만 빈 값을 `--`로 바꾼다.

| 이름 · 타입 | 생성과 사용 |
|---|---|
| `userId: Id` | 신규 닉네임 등록 성공 시 발급한다. 다른 폰에서 기존 닉네임으로 접속해도 같은 사용자·펫을 가리킨다. |
| `deviceId: Id` | 앱이 생성해 기기에 보관한다. 재실행 시 재사용하며 다른 기기로 복사하지 않는다. 공용 API 2의 `sender`에만 이 기기 식별값을 사용한다. |
| `collectionId: Id` / `feedbackId: Id` | 개인 수집 1건 / 피드백 1건의 참여 UUID. 전송 전에 발급해 재시도 시 유지한다. 피드백에 연결할 여러 `collectionId`는 §09 기준으로 팀 서버가 조회한다. |
| `windowId: Id` | 수집 세션의 완료된 10초 구간마다 발급한다. 같은 구간 내 서로 다른 센서 기록이 공유한다. |
| `requestId: Id` | 등록·먹이 주기·뽑기·착용 같은 변경 요청마다 발급한다. 같은 버튼 동작을 재전송하면 같은 값이다. |
| `sensorNo: Int` | 1~34. 앱·DB 간 표준 키. BLE 이름 또는 공용 서버 문자열과의 변환은 ⑤의 센서 번호 대응표를 ① 수집과 ③ 공용 통신이 공유한다. |
| `measuredAt` / `collectedAt` / `submittedAt` | 센서의 측정 시각 / 폰의 실제 현장 수신 시각 / DB가 피드백을 처음 접수한 시각. 팀 계약은 모두 UTC ISO 8601 문자열이며 소수 초를 허용한다. |
| `windowStartAt` / `storedAt` | 폰에서 구간이 시작된 시각 / 팀 DB 커밋 시각. 전송 지연이 있어도 원래 측정·수집 시각을 유지한다. |

**날짜와 경계.** 하루는 `Asia/Seoul` 00:00 이상 다음 날 00:00 미만이다. 첫 수집과 피드백의 수집일·시간대는 `collectedAt`을 쓴다. 피드백은 같은 수집일에만 신규 제출하며, 일일 피드백 먹이는 `submittedAt`의 KST 날짜로 합산한다. 수업 API 2의 `time`에만 Unix **초**로 변환한다. 예를 들어 `2026-11-23T03:00:00Z`는 한국 12시, Unix `1795402800`이다.

**팀 호출의 공통 결과.** 성공은 `{"ok":true,"data":…}`, 실패는 `{"ok":false,"error":{"code":"…","message":"…","retryable":false}}`로 통일한다. 이후 표의 출력은 성공 시 `data` 안의 내용이다. 공용 HTTP 응답은 통신 모듈에서 별도로 해석한다.

## 03  공용 API 1과 지도

**실제 HTTP 계약** · `GET http://203.255.81.72:10021/sensor/api/map` · 요청 쿼리와 본문 없음. 앱 실행, 지도 진입, 지도 표시 중 5분마다 최신 센서 정보를 받는다. 근거: SM-1~4, EX-5·7.

```json
[{"sensor":"sensor 18","latitude":36.62752,"longitude":127.453162,
  "temperature":8,"co2":1112,"time":"Tue Nov 10 07:09:55 2026",
  "fresh":false,"mode":"direct"}]
```

| 수업 서버 응답 키 | 타입 · 앱 처리 |
|---|---|
| `sensor`, `latitude`, `longitude` | String, Num, Num. 센서 설치 좌표다. 번호 1~34만 지도 대상이며 pws01·vs01·vs02는 제외한다. 응답에 없는 센서의 좌표는 생성하지 않는다. |
| `temperature`, `co2` | Int ℃(소수점 버림), Int ppm. 습도 키는 없다. 31·32의 지도 온도는 원시값과 관계없이 `--`다. |
| `time`, `mode`, `fresh` | 영문 요일·월명이 있는 KST 문자열, `direct/mobile`, Bool. 센서별로 시각을 파싱해 가장 최근 행을 고른다. 동일 시각은 표시용으로 mobile을 우선한다. |
| 지도 표시 데이터 | 앱 객체 `MapMarker{sensorNo:Int,latitude:Num,longitude:Num,temperatureC:Num?,co2Ppm:Int,lastSeenAt:Time,fresh:Bool,mode:String,isShadow:Bool?}`. 이 문서의 `Time`은 §02의 UTC 문자열이다. |

**지도에 겹쳐 표시할 두 값.** 갱신 상태는 API 1에서 읽는다. 마지막 측정이 24시간을 넘으면 장기 미수신으로 표시한다. 음영 여부는 팀 DB의 `getShadowSites()`로 받아 `sensorNo`로 연결한다. 초기 로딩·실패이고 음영 캐시도 없으면 `isShadow=null`로 두고 보너스 확정 표시를 보류한다. 공용 API의 `fresh=false`만으로 음영 판정을 만들지 않는다.

**지도와 우왕이.** ①이 지도 진입·갱신을 ③의 API 1 호출과 연결한다(SM-2, SM-3-1, SM-4, EX-5, EX-7). 우왕이의 지도 좌표는 폰 GPS를 따라 움직인다. 마커 탭은 해당 지점의 상세 카드를 연다. 개인 수집 후보는 §06, 말풍선·표정·배경은 §10, 현장 의뢰는 §12를 따른다. 공용 조회 실패 시 캐시와 마지막 갱신 시각을 표시한다. 캐시가 없으면 조회 실패·재시도 상태로 간다. 공용 지도 응답과 팀 DB 환경값은 갱신 시각과 소수점 정밀도가 다를 수 있다.

## 04  BLE 패킷과 공통 측정 객체

**입력**은 실제 주변에서 받은 `0x181A` 서비스 광고의 Local name, 서비스 데이터, MAC, RSSI, 수신 시각이다. 하단 ‘센서’ 탭(접근성 설명 ‘센서 수집 열기’) → ‘수집 시작’으로 전경 연속 스캔을 시작한다. 마커 선택은 필요 없다. 앱이 백그라운드로 가거나 사용자가 중지하면 스캔을 멈추고 미완료 구간은 기여에서 제외한다. 모의 광고는 DC-7의 테스트 경로에서만 사용한다. 이름과 길이가 함께 맞아야 하며 모든 다중 바이트 숫자는 Little-Endian이다. 근거: DC-1~4.

| 센서 | 바이트 오프셋과 해석 |
|---|---|
| 연구실 29대 · 8바이트 | 0~1 CO₂(uint16, ppm), 2~3 온도(int16 ÷ 100, ℃), 4~7 Unix 초(4바이트). 수업용 5개 번호 제외. |
| opensrc1~5 · 13바이트 이상 | 0~1 온도(int16 ÷ 100), 2~3 습도(uint16 ÷ 100), 4 AQI(uint8), 5~6 TVOC(uint16, ppb), 7~8 eCO₂(uint16, ppm), 9~12 Unix 초(uint32). 뒤의 검증용 바이트는 읽지 않는다. |
| 이름 변환 | opensrc1→07, opensrc2→15, opensrc3→31, opensrc4→32, opensrc5→33. 예: BLE `opensrc1` → 앱 `sensorNo=7` → 공용 요청 `sensor 07`. |

연구실 BLE 광고 이름은 `sensor` 뒤에 공백 한 칸과 한두 자리 번호가 온다. `sensor 1`과 `sensor 01`은 모두 `sensorNo=1`로 인식하고, 공용 API 2에는 `sensor 01`로 전송한다. 수업용 5대의 BLE 이름은 위 표의 `opensrc1`~`opensrc5`다. 공용 API v4 3쪽에 나오는 `sensor1`·`sensor01`은 HTTP 요청에서 허용하는 표기다.

**`Measurement` · ①이 수신한 BLE 광고를 ⑤가 정규화하고 ③의 저장·통신 모듈과 화면이 공유한다.**

| 키 | 타입 | 규칙 |
|---|---|---|
| `sensorNo`, `sensorMac` | Int, String | 등록 번호와 실제 수신한 MAC. MAC은 공용 전송에 사용한다. |
| `measuredAt`, `collectedAt`, `rssiDbm` | Time, Time, Int | 해석 가능한 측정 시각, 현장 수신 시각, RSSI ≥ −85 dBm. |
| `temperatureC`, `humidityRh` | Num?, Num? | 정상 지원 항목은 −30~50℃, 0~100%RH(경계 포함). 연구실 습도는 null. 31·32의 온습도는 수리 전 항상 null. 정상 장비의 실제 0℃는 값이다. |
| `co2Ppm`, `eco2Ppm` | Int?, Int? | 연구실은 CO₂, 수업용은 eCO₂만 채운다. 해당 값이 400~5,000 ppm 범위여야 한다. 다른 키는 null. |
| `aqi`, `tvocPpb` | Int?, Int? | 연구실은 null. 수업용은 디코딩 원시 정수. 31·32도 참고용으로 보관하며 보상·온습도 통계 판정에 쓰지 않는다. |

미등록·형식 오류·범위 밖 필수값·약한 RSSI는 후보에서 제외한다. **31·32는 eCO₂·시각·형식·신호가 유효하면 정상 수집 후보**다. 스캔 목록은 센서 번호, RSSI(dBm), 수신 시각, 온도를 표시한다. 습도·CO₂·eCO₂는 수신값이 있는 항목만 표시한다. 목록은 1초마다 갱신하며 31·32의 온도는 `--`다. 표시 갱신 자체는 수집 기여를 만들지 않는다.

## 05  공용 API 2 업로드와 예외 경로

**실제 HTTP 계약** · `GET http://203.255.81.72:10021/sensor/sensing/`. 본문과 인증 헤더 없이 쿼리로 보낸다. 경로 끝에 슬래시가 필요하고 마지막 쿼리값에는 붙이지 않는다. 근거: DC-5~7, EX-4~6, NF-13.

| 쿼리 키 | 타입 · 필수 | 값 |
|---|---|---|
| `mac`, `sensor` | String · 필수 | 센서 MAC, `sensor NN`. HTTP 클라이언트로 쿼리를 인코딩한다. |
| `sender`, `mode` | String · 필수 | 전송한 폰의 `deviceId`, 고정값 `mobile`. |
| `temp`, `co2`, `time` | Num, Int, Num · 필수 | ℃, ppm, Unix 초. 수업용은 `eco2Ppm`을 `co2`로 전송한다. |
| `rssi` | Int · 공용 선택 | 팀 앱은 수신 RSSI(dBm)를 보낸다. 습도·AQI·TVOC는 팀 DB 경로로만 전달한다. |

**예시 쿼리 데이터** · HTTP 클라이언트가 아래 값을 GET 쿼리로 변환한다. 이 예시는 운영에 보내지 않는다.

```json
{"mac":"88:A2:9E:9B:5F:09","sensor":"sensor 07",
 "sender":"10000000-0000-4000-8000-000000000002","mode":"mobile",
 "temp":29.5,"co2":710,"time":1795402800,"rssi":-58}
```

**성공:** HTTP 200과 `{"status":"success","message":"Data received","id":123}`. 앱은 양의 정수 `id`를 로컬에 저장한 뒤 팀 DB 쓰기를 시작한다. **실패:** HTTP 400의 `error`를 읽는다. 필수 키 누락·빈 문자열·숫자 변환 오류 등 입력 오류는 같은 값으로 재전송하지 않는다.

| 저장 대상 | 공용 단계 | 팀 DB 단계 |
|---|---|---|
| 일반 운영 측정 | API 2 성공 확인 및 id 보관 | 운영 기록, `publicRoute="UPLOADED"`, `publicId=123` |
| 31·32 운영 측정 | 수리 전 호출 생략. 필수 temp에 오류값을 넣지 않는다. | 운영 기록, `publicRoute="TEMP_UNAVAILABLE"`, `publicId=null` |
| 테스트 | 공용 요청 0건 | 테스트 전용 공간. 운영 건수·음영 순위·보상·랭킹은 그대로다. |

전송 **전** 네트워크 실패만 5초 간격 최대 3회 재시도하고 대기열로 보낸다. 전송 후 응답 유실로 공용 저장 여부가 불명확하면 `PUBLIC_UNKNOWN`으로 보류한다. 자동 재전송·보상을 하지 않는다. 공용 성공 후 팀 DB만 실패하면 **기존 UUID와 공용 id 그대로 팀 DB만 재시도**한다. 미완료 로컬 기록은 최초 수집 후 24시간까지 보관한다. 현재 앱은 공용 요청을 내보내기 직전에 `SENDING_PUBLIC`을 기기에 기록한다. 응답을 처리하기 전에 앱이 종료돼 이 기록이 남으면 재실행 시 `PUBLIC_UNKNOWN`(공용 저장 확인 필요)으로 바꾸고 자동 재전송하지 않는다. 연결 단계에서 실패해 요청이 나가지 않은 기록만 `NEED_PUBLIC`으로 다시 보낸다.

## 06  구간 선택과 수집 저장 계약

**① 수집 → ⑤ 후보 판정 → ③ 팀 DB** · `commitCollection(input) → CollectionResult`. 한 완료 구간에서 유효 측정은 여러 건 저장할 수 있고, 한 사용자의 기여는 최대 1건이다. 근거: DC-3-4, DC-5~7, RW-1~6, NF-6~8.

1. 수집 시작을 기준으로 겹치지 않는 10초 구간을 만든다. 중지 시 미완료 구간은 기여에서 제외한다. 구간에서 얻은 최신 유효 폰 GPS 좌표와 센서 설치 좌표(§03 또는 그 캐시) 사이의 지표면 거리(m, Haversine)를 사용한다. 좌표를 비교할 수 있는 센서만 대상으로 하고, 거리 동률은 센서 번호가 작은 순이다.
2. **펫 표시 센서**는 이 구간에 유효한 BLE 광고를 실제로 받은 센서 중 GPS 거리가 가장 가까운 곳이다. 같은 측정을 반복 수신해도 포함한다. 그 센서의 마지막 유효 광고를 폰 수신 시각(`collectedAt`)으로 골라 §10에 전달한다. GPS 거리로 비교할 곳이 없으면 펫은 마지막 실제 수신 기록을 유지한다.
3. **개인 기여 센서**는 이 사용자가 이미 기여로 인정받은 `(sensorNo, measuredAt)`을 먼저 제외한 뒤 고른다. 남은 측정 중 센서별 최신 `measuredAt` 한 건을 추리고 GPS 거리가 가장 가까운 한 곳을 `candidateSensorNo`로 정한다. 다른 학생이 이미 수집한 측정도 본인에게 새 측정이면 후보가 된다. 현재 앱은 서버가 승인한 (센서 번호, 측정 시각)을 사용자별로 기기에 48시간 보관해 후보 제외에 쓴다. 같은 폰에서 계정을 바꾸면 그 사용자의 이력만 사용하고, 계정 전환 뒤 늦게 도착한 승인 응답은 요청한 사용자의 이력에만 반영한다. 앱을 다시 실행해도 이 이력과 이미 공용 전송한 측정을 유지한다. 서버는 사용자별 승인 이력을 별도로 확인한다(§07). 새 후보 또는 비교 가능한 GPS가 없으면 `candidateSensorNo=null`이고 개인 기여는 0회다. RSSI는 신호 유효성 검사와 동일 측정의 반복 광고 중 전송할 수신값 선택(최대 RSSI)에 쓴다. 공용 전송은 센서별 새 유효 측정 최대 1건이다.
4. 구간 종료 시 개인 기여 후보와 식별자를 고정한다. 센서별로 §05의 경로를 거치며 전송에 실패해도 차순위 센서로 바꾸지 않는다. 도착 순서가 달라도 모든 기록에 원래 `windowId`, `windowStartAt`, 같은 `candidateSensorNo`를 전달한다. 테스트 모드는 별도 테스트 저장소에 바인딩한다.

**요청 필드 전체** · `collectionId:Id, userId:Id, windowId:Id, windowStartAt:Time, candidateSensorNo:Int?, measurement:Measurement, publicRoute:Enum, publicId:Long?`. `measurement.collectedAt`은 해당 구간 안에 있어야 한다. `candidateSensorNo`는 개인 기여에 선정한 센서 번호 또는 null이다. 펫 표시 센서와 다를 수 있다. null이어도 유효 환경 표본은 §05의 경로로 저장할 수 있다. 음영 여부·기여 승인·지급량은 DB가 결정한다.

```json
{"collectionId":"10000000-0000-4000-8000-000000000003",
 "userId":"10000000-0000-4000-8000-000000000001",
 "windowId":"10000000-0000-4000-8000-000000000004",
 "windowStartAt":"2026-11-23T03:00:00Z","candidateSensorNo":31,
 "measurement":{"sensorNo":31,"sensorMac":"B8:27:EB:D3:40:06",
   "measuredAt":"2026-11-23T03:00:00Z","collectedAt":"2026-11-23T03:00:03Z",
   "rssiDbm":-53,"temperatureC":null,"humidityRh":null,
   "co2Ppm":null,"eco2Ppm":715,"aqi":2,"tvocPpb":200},
 "publicRoute":"TEMP_UNAVAILABLE","publicId":null}
```

**성공 예시** · 이 예시에서 31번은 수집 시간대에 음영이며, 사용자의 오늘 첫 기여다. 음영 잔여는 0에서 1이 된다.

```json
{"ok":true,"data":{"collectionId":"10000000-0000-4000-8000-000000000003",
 "credited":true,"isShadowBefore":true,"measurementAdded":true,
 "grants":[{"reason":"FIRST_SENSOR_DAY","food":5}],"foodBalance":5,
 "normalRemainder":0,"shadowRemainder":1,"replayed":false}}
```

결과 타입은 순서대로 Id, Bool, Bool, Bool, Grant[], Long, Int, Int, Bool이다. `credited=false`도 유효한 저장 성공이다. 비후보·중복 측정 기여에는 지급 목록이 비어 있다. `replayed=true`는 같은 요청을 돌려받은 것으로, UI는 보상 알림을 다시 띄우지 않는다.

## 07  음영지역과 보상을 한 번만 반영하는 방법

**전처리·보상·DB가 공유하는 저장 순서.** `commitCollection`의 운영 처리는 한 트랜잭션에서 순서를 보장한다. 두 폰이 동시에 제출하면 한 건이 먼저 확정된 것과 같은 결과여야 한다. 근거: SM-3, RW-1~7, NF-6·23.

1. 기존 `collectionId`면 저장된 처리 결과를 반환한다. 같은 ID를 다른 내용에 사용하면 `ID_CONFLICT`다. 동일 사용자의 같은 센서·측정 시각은 다시 기여로 인정하지 않는다.
2. KST 00·03·06·09·12·15·18·21시에 직전 3시간의 운영 유효 측정을 기준으로 다음 3시간의 음영지역을 확정한다. 직전 구간은 시작 포함·끝 제외이며 측정 시각(measuredAt)으로 분류하고 경계까지 DB에 확정된 표본을 사용한다. 1~34번의 고유 측정 수를 0건 지점까지 포함해 오름차순으로 정렬하고, 동률은 센서 번호순으로 하위 5곳을 고른다. 직전 구간이 모두 0건이면 01~05다. 확정한 목록은 해당 3시간 동안 고정한다. 지연 제출·재전송에도 개인 기여의 `isShadowBefore`는 원래 수집 시각(collectedAt)이 속한 구간의 확정 목록으로 판정한다.
3. 환경 측정은 `(sensorNo, measuredAt)`별 1건이다. 새 측정은 해당 센서·측정 시간대에 한 번만 센다. 이미 확정한 음영 목록은 소급 변경하지 않는다. 다른 사용자가 같은 측정을 수집하면 환경 표본은 그대로여도 해당 사용자의 첫 기여는 가능하다. 31·32의 유효 eCO₂도 이 건수에 포함한다.
4. §06에서 정한 개인 기여 후보에 대해 팀 DB가 같은 사용자·구간과 같은 사용자·측정의 승인 이력을 다시 확인한다. 기존 인정 기록이 없을 때만 기여 1회를 확정한다. 후보 확정 후 동시 요청으로 중복이 확인되면 기여는 0회이며 후보는 그대로다. 같은 계정의 서로 다른 폰이 겹치는 10초 구간을 제출하면 이미 확정된 기여 구간과 겹치면 후속 건의 개인 기여·보상은 0이다. 새 유효 환경 표본은 3번에 따라 저장한다. `[시작, 시작+10초)`의 경계가 맞닿은 두 구간은 겹치지 않는다.
5. 오늘 해당 센서 첫 기여면 먹이 5개. 첫 기여도 해당 지역 카운터에 포함한다. 일반 5회당 3개, 음영 5회당 10개를 지급한다. 지역별 5회 보상은 KST 수집일별로 계산한다. 같은 날에는 세션 간 잔여 횟수를 이어 세고, 자정부터 새 날짜의 진행도는 각각 0/5에서 시작한다. 지연 전송은 원래 수집일의 보상에 반영한다.
6. 참여 기록·카운터·잔액·지급 이력을 함께 저장한다. 보상 이력의 유일 키는 `(참여 UUID, reason)`이다. 한 건에 첫 수집과 누적 달성이 겹치면 두 사유가 함께 지급된다.

**`getShadowSites() → {sites: ShadowSite[], updatedAt: Time?}`**. `ShadowSite{sensorNo:Int, uniqueMeasurements:Long}`. 현재 구간에 적용할 5개를 정렬해 반환한다. uniqueMeasurements는 선정에 쓴 직전 구간의 건수이고 updatedAt은 이번 구간의 시작 시각이다. 초기 시각은 null일 수 있다. 앱은 팀 DB 변경을 구독하거나 변경 시 다시 조회하여 지도 아이콘을 갱신한다.

**경계 예시.** 09~12시에 05번이 음영이고 사용자가 11:59에 이 센서에서 음영 5회째를 채우면 먹이 10개다(오늘 첫 보상은 이미 수령). 12:00에 직전 09~12시 표본으로 재선정해 05번 대신 06번이 들어가면, 12:00부터 05번 수집은 일반으로 센다. 11:59 기록이 12시 이후에 저장돼도 원래 구간의 음영 보상을 적용한다. 자정의 선정 기준은 전날 21~24시다.

## 08  닉네임 접속과 펫 상태

**앱 ↔ 팀 DB 접근 모듈** · 아래 호출은 HTTPS로 연결하는 관리형 DB 어댑터가 제공한다. 화면 담당은 공급사 SDK 대신 같은 입력과 결과를 사용한다. 근거: US-1~3, NF-11·19·21·24.

| 호출 | 요청 | 성공 시 data / 주요 실패 |
|---|---|---|
| `registerUser` | `{requestId:Id,nickname:String}` | `UserState`. 닉네임 2~10자, 중복이면 `NICKNAME_TAKEN`. 사용자·기본 펫을 한 번에 만든다. |
| `loginByNickname` | `{nickname:String}` | 기존 `UserState`. 없으면 `NICKNAME_NOT_FOUND`. 새 사용자나 펫을 만들지 않는다. |
| `getUserState` | `{userId:Id}` | `UserState`. 기기에 남아 있는 사용자로 자동 접속할 때 사용한다. 알 수 없는 UUID는 `USER_NOT_FOUND`. |

**`getDailyQuests(userId) → DailyQuests`**는 해당 사용자의 오늘(KST) 수집·먹이 현황을 조회한다. `day`는 기준일, `sites`는 등록 센서 번호 목록, `completedSites`는 그날 첫 수집을 완료한 센서 번호 목록이다. `normal`·`shadow`는 일반·음영 기여 횟수이며, `firstFood`·`normalFood`·`shadowFood`·`feedbackFood`는 사유별 당일 지급량이다. 14일 의견 수에 따른 현장 의뢰는 §12의 `getFieldQuests`에서 조회한다.

**`UserState`** = `{userId:Id,nickname:String,pet:PetState,normalTotal:Long,shadowTotal:Long,normalRemainder:Int,shadowRemainder:Int}`. Total은 전체 승인 기여 누계, Remainder는 조회일(KST)의 지역별 승인 기여 횟수를 5로 나눈 나머지다. ①은 일반·음영 진행도를 각각 0/5~4/5로 표시하고 수집 성공 시 §06 결과로 갱신한다.

**`PetState`** · 펫 화면·보상 로직이 동일하게 읽는 키

| 필드 | 타입과 초기값 | 의미 |
|---|---|---|
| `level`, `progress`, `foodBalance` | Long, 각각 1·0·0 | 현재 레벨, 그 레벨에서 먹인 개수, 보유 먹이 |
| `stage` | Enum, `EGG` | `EGG / BABY / HATCHLING / ADULT`. 1·6·11·16레벨부터 변경 |
| `drawCount`, `nextDrawCost` | Long, 0·30 | 성공한 개별 추첨 수와 단일 뽑기 비용 30. 차감 가능 여부는 레벨·보유 목록도 확인 |
| `ownedCostumes`, `equippedCostume` | String[], String?, 초기 []·null | 보유 중인 고유 코드와 착용 1개. 기존 코드의 호환 기준과 새 50종의 등급 구성은 §11을 따른다. |
| `costumeStars` | 코드 → 정수(0~3), 초기 {} | 보유 코드별 성급. 미보유 코드는 키가 없고 첫 획득은 0성이다. 기존 보유 기록에 성급이 없으면 0성으로 읽는다. |

**닉네임 처리.** 입력 양끝 공백을 제거하고 NFC 정규화한 문자열로 길이·중복을 검사한다. 길이는 유니코드 코드포인트 수, 대소문자는 구분한다. 등록은 DB에서 원자적으로 유일성을 검사한다. 같은 닉네임으로 폰 B에 접속하면 폰 A와 같은 `userId`·펫이 반환되고 공용 업로드 `sender`는 B의 `deviceId`다. 기존 닉네임만으로 접속하는 방식에는 본인 확인이 없다.

**로컬 설정.** 말풍선 표시 여부, 자동 접속용 `userId`, 이 폰의 `deviceId`를 보관한다. 재실행 시 말풍선 설정과 해당 사용자가 이 폰에서 마지막으로 실제 수신한 §10의 환경 기록을 복원한다. 마커 탭은 이 기록을 바꾸지 않는다.

## 09  현장 피드백 작성과 제출

**시간대 조회.** `getFeedbackSlots({userId:Id,sensorNo:Int})`는 서버 기준 당일 KST의 `{collectionDate:Date,slots:FeedbackSlot[]}`를 반환한다. `Date`는 YYYY-MM-DD, `slotStartHour`는 0·3·6·9·12·15·18·21이다. 전 시간대를 3시간씩 나누며 시작은 포함하고 끝은 제외한다. 21:00은 당일 21~24시, 00:00은 새 수집일의 00~03시다. 시작 시각 0은 유효한 선택값이며, 미선택 상태는 별도로 둔다. 서버가 본인의 운영 개인 수집 중 `credited=true`인 고유 `collectionId`를 실제 수신 시각(`collectedAt`)으로 분류한다. 테스트·비기여·재전송 중복은 제외한다. 기록이 1건 이상인 시간대만 반환한다.

`FeedbackSlot{slotStartHour:Int,evidenceCount:Int,alreadySubmitted:Bool,canSubmit:Bool,previewFood:Int,previewFoodWithPhoto:Int}`. 작성자는 **센서 → 시간대**를 직접 선택한다. 두 예상값은 각각 사진 없이 제출할 때와 1장을 첨부할 때의 지급량(20개·30개)이다. 근거가 1건이면 “현재 근거 1건 · 지금 제출하면 먹이 20개”라고 표시한다. 사진을 선택하면 30개, 빼면 20개로 갱신한다. 이미 글을 쓴 시간대는 `alreadySubmitted=true`와 제출 당시 확정 근거 건수를 반환한다. 제출 불가 시 두 예상값은 0이다.

**사진 저장소 호출.** `uploadFeedbackPhoto(userId, feedbackId, jpeg) → String`은 JPEG 바이트를 업로드하고 사진 키를 반환한다. `deleteFeedbackPhoto(photoKey) → Bool`은 미사용 업로드를 정리할 때 사용한다. 의견과 근거를 저장하는 호출은 아래와 같다.

**`submitFeedback(input) → FeedbackResult`** · ① 입력 → ③ 팀 DB의 서버 측 저장 경로(예: Supabase RPC). 서버는 ⑤의 근거 판정·보상 규칙을 적용한다. 게시판에서 직접 작성하거나 현장 의뢰에서 진입해도 같은 처리다. 근거: FB-1~4, RW-4·5·7, NF-6·10.

| 요청 키 | 타입 | 허용값 |
|---|---|---|
| `feedbackId`, `userId` | Id 각각 | 최초 제출에 발급한 참여 UUID와 접속 사용자. 재시도에는 같은 UUID를 사용한다. |
| `sensorNo`, `collectionDate`, `slotStartHour` | Int, Date, Int | 선택한 센서·KST 수집일·3시간대 시작 시. 서버가 근거 건수와 보상을 직접 계산한다. |
| `feltTemp`, `feltHumidity` | Enum 각각 | 온도 `COLD / OK / HOT`, 습도 `DRY / OK / HUMID`. 센서가 습도를 지원하지 않아도 학생의 체감은 입력할 수 있다. |
| `issues` | Enum[] | 1개 이상 중복 없이 `NONE / NO_SHADE / STRONG_WIND / ODOR / NO_SEAT / OTHER`. ‘개선 필요 없음’인 NONE은 단독 선택. |
| `memo` | String? | 선택. 최대 100자(코드포인트). 공백만 있으면 null. |
| `photoKey` | String? | 선택한 현장 사진 한 장의 저장 키. 미첨부는 생략 또는 null. 서버는 해당 사용자·피드백 UUID에 업로드된 이미지인지 확인한다. |

**사진 첨부.** 작성 화면에서 직접 촬영하거나 현장에서 찍어 둔 사진 한 장을 고른다. 제출 전 미리보기·교체·제거가 가능하다. ③의 사진 업로드 경로는 `(userId,feedbackId,이미지) → photoKey`를 제공하며 사진은 팀 저장소에 둔다. 사진을 선택한 경우 업로드 완료 후 그 키로 제출한다. 실패하면 입력을 유지하고 재시도 또는 사진 제거 후 제출을 선택한다. 게시 성공 시에만 사진과 보상을 글에 연결한다. 같은 제출을 재시도할 때 원래 키를 재사용하고, 게시가 확정된 사진은 덮어쓰지 않는다. 게시되지 않은 임시 사진은 정리한다.

```json
{"feedbackId":"10000000-0000-4000-8000-000000000005",
 "userId":"10000000-0000-4000-8000-000000000001",
 "sensorNo":1,"collectionDate":"2026-12-06","slotStartHour":12,
 "feltTemp":"HOT","feltHumidity":"OK","issues":["NO_SHADE"],"memo":"오후에 그늘에서 쉴 곳이 부족했어요.","photoKey":null}
```

```json
{"ok":true,"data":{"feedbackId":"10000000-0000-4000-8000-000000000005",
 "sensorNo":1,"collectionDate":"2026-12-06","slotStartHour":12,
 "submittedAt":"2026-12-06T09:00:00Z","evidenceCount":35,"todayCount":1,
 "awardedFood":20,"dailyFeedbackFoodGranted":20,"responseBefore":9,"responseAfter":10,
 "grants":[{"reason":"FEEDBACK","food":20}],"foodBalance":43,"replayed":false}}
```

**제출 판정과 저장.** 동일 UUID·동일 입력으로 이미 성공했으면 자정이 지났어도 최초 결과를 재생한다. 다른 입력으로 재사용하면 `ID_CONFLICT`다. 신규 요청에 대해서는 다음을 팀 서버에서 한 트랜잭션으로 처리한다.

1. DB 접수 시각의 KST 날짜가 수집일과 같아야 한다. 해당 사용자·센서·수집일·시간대에 글이 있는지 검사하고, 서버에 승인된 본인 기록을 다시 조회한다. 해당 묶음의 근거가 1건 이상이어야 한다. 작성 당시의 GPS 위치와 수집 후 경과 시간은 제출 자격에 쓰지 않는다.
2. 글과 확정된 근거 UUID 전체를 연결한다. 실제 수신 시각은 연결된 각 수집 기록에 보존한다. 선택한 수집일·시간대와 서버 제출 시각을 따로 저장한다. 이후 수집은 수집 실적·수집 보상에만 반영한다. 같은 사용자의 같은 묶음은 다른 기기에서도 글 1건이다. 동일한 수집 시간대에도 센서마다 각각 한 글을 쓸 수 있고, 같은 센서의 다른 시간대에도 한 글씩 쓸 수 있다. 12~15시 수집분은 같은 날 18시에도 12~15시를 선택해 제출할 수 있다.
3. 유효 근거가 1건 이상인 글의 보상은 근거 건수에 관계없이 사진 미첨부 20개, 현장 사진 1장이 글에 연결되면 총 30개다. 신규 유효 글마다 전액 지급하며 하루 지급 총량에 제한이 없다. 사진은 유효 수집 근거 건수와 의견 수를 늘리지 않는다. ‘개선 필요 없음’에도 같은 규칙을 쓴다. 피드백 먹이의 일일 누계에는 수집 먹이를 포함하지 않는다.
4. ③은 같은 센서·시간대의 신규 제출을 직렬화한다. 글을 쓰기 직전과 쓴 직후에 같은 KST 접수일을 기준으로 §12의 공통 SQL 집계에서 `responseN`을 읽어 `responseBefore`와 `responseAfter`로 저장한다. 글·근거·먹이·잔액·두 수치는 같은 트랜잭션에서 확정한다. 성공한 새 글은 응답을 1 늘린다. 재전송은 처음 저장한 두 수치를 반환한다.

**실패와 표시.** 수집일이 지났으면 `FEEDBACK_EXPIRED`, 본인의 유효 근거가 0건이면 `NOT_ELIGIBLE`, 같은 묶음에 새 UUID로 다시 제출하면 `FEEDBACK_EXISTS`다. 잘못된 센서·시간대·응답 형식 또는 해당 글에 연결할 수 없는 사진 키는 `INVALID_INPUT`이다. 제출에 성공하면 ①은 서버의 실제 지급량과 응답 수 변화를 표시한다. 예시의 제출 시각은 KST 18:00, 제출 전 잔액은 23개다. v1.2 코드의 `FEEDBACK_EXPIRED` 조건은 KST 수집일 경계로 교체하고, 기존 `DAILY_LIMIT`의 하루 3건 거절 분기는 제거한다. 피드백 먹이에도 하루 상한을 적용하지 않는다.

## 10  환경값 조회와 우왕이 표현

**우왕이 환경 입력.** 완료된 10초 구간에서 §06의 펫 표시 센서가 정해지는 즉시, 해당 센서의 마지막 유효 BLE 광고로 `PetObservation{sensorNo:Int,collectedAt:Time,measurement:Measurement}`을 갱신한다. `collectedAt`은 해당 `measurement.collectedAt`이다. ⑤가 온습도 상태를 분류해 행동·배경을 결정하고 ①이 표시한다. 같은 측정의 반복 광고나 기여 중복으로 보상이 없어도 실제 수신 시각은 갱신한다. 펫 표정·배경·말풍선은 공용 업로드와 팀 DB 응답을 기다리지 않고 갱신한다. 수집으로 받은 먹이 잔액은 팀 DB 저장 성공 응답을 받은 뒤 1초 이내에 반영한다. 최근 기록보다 늦게 도착한 과거 기록이나 재시도 응답은 화면을 되돌리지 않는다. 근거: SM-2·4, ES-1~5, NF-2·5·9.

`getSiteEnvironment({sensorNo:Int}) → SiteEnvironment`는 요청한 센서의 온도·습도·eCO₂ 각각에 대해 가장 최근 유효값과 그 값의 측정 시각(`measuredAt`)을 독립적으로 반환한다. 유효값에는 만료 기한을 두지 않는다. 예를 들어 마지막 유효 온도가 14:00, 마지막 유효 습도가 13:50이면 두 시각을 각각 반환한다. 지도 마커 선택이나 이 조회 결과로 우왕이의 실제 수신 기록을 덮어쓰지 않는다.

| SiteEnvironment 키 | 반환 형식 |
|---|---|
| `sensorNo`, `siteName` | Int, String. DB 조회를 요청한 지점이다. |
| `temperatureC`, `tempMeasuredAt` | Num?, Time?. 온도 값과 그 값을 얻은 측정 시각. |
| `humidityRh`, `humidityMeasuredAt` | Num?, Time?. 유효 습도와 그 값의 독립적인 측정 시각. |
| `co2Ppm`, `aqi`, `tvocPpb` | Int? 각각. 항목별 마지막 유효 CO₂·AQI·TVOC 값. 유효값이 없으면 null. |
| `lastObservedAt` | Time?. 해당 센서에서 저장된 가장 최근 측정의 measuredAt. 항목별 유효값의 시각과 다를 수 있다. |
| `eco2Ppm`, `eco2MeasuredAt` | Int?, Time?. 유효 eCO₂와 그 시각. 후순위 기침 연출에서 사용할 수 있다. |

```json
{"ok":true,"data":{"sensorNo":18,"siteName":"sensor 18",
 "temperatureC":29,"tempMeasuredAt":"2026-11-20T03:00:00Z",
 "humidityRh":null,"humidityMeasuredAt":null,"eco2Ppm":null,"eco2MeasuredAt":null,
 "co2Ppm":700,"aqi":null,"tvocPpb":null,"lastObservedAt":"2026-11-20T03:00:00Z"}}
```

지점 DB 조회에서 유효 기록이 없는 항목은 그 값과 측정 시각이 모두 null이다. 지점명이 없으면 `sensor NN`을 표시한다. 31·32는 수리 확인 전 온습도의 과거 기록도 차단한다. 우왕이는 다음 실수신까지 마지막 실제 기록과 수신 시각을 유지한다. 다른 센서의 새 기록이 들어오면 온습도와 배경을 함께 갱신한다.

| 앱 계산 | 표시 |
|---|---|
| 온도 ≤10 / ≥28 / 사이 / null | `COLD / HOT / NORMAL / MISSING` → 떨기 / 땀 / 기본 / 기본 행동 |
| 습도 ≤30 / ≥65 / 사이 / null | `DRY / HUMID / NORMAL / MISSING` → 사막 / 물방울 / 기본 / 기본 배경 |
| 우왕이 탭 / 실수신 기록 없음 | 지도 마커로 센서 상세 패널을 연 상태에서 우왕이를 탭할 때마다 말풍선을 켜거나 끄고 기기에 설정을 저장한다. 말풍선에 지점, 실제 수신 시각과 온습도를 표시한다. 값이 없으면 `--`, 첫 수신 전은 기본 행동·기본 배경이다. 탭과 GPS 이동 자체는 기여 0회다. |

**인수 예시.** A의 습도 70%를 수신한 뒤 B(연구실 센서, 29℃) 근처로 이동하면 지도 우왕이는 GPS를 따라간다. B의 유효 광고를 실제 수신해 B가 선정되면 땀·기본 배경·습도 `--`와 B 수신 시각으로 바뀐다. 31·32로 바뀌면 온습도 모두 `--`다. A 마커를 열거나 앱을 다시 실행해도 더 최근 실수신이 없으면 B 기록을 유지한다.

## 11  먹이 사용과 코스튬 및 랭킹

**변경은 팀 DB에서 한 번만 반영한다.** `userId`와 `requestId`는 네 변경 호출의 필수 Id다. 같은 요청의 재전송에는 같은 결과를 돌려준다. 앱은 잔액을 DB의 결과로 갱신한다. 근거: GR-1~4, CS-1~4, RK-1~2, NF-22~24.

| 메서드 | 추가 입력 | 성공 시 data |
|---|---|---|
| `feedPet` | 없음 | `{pet:PetState,leveledUp:Bool,evolved:Bool,replayed:Bool}` |
| `drawCostume` | 없음 | `{pet:PetState,drawnCostume:String,rarity:Enum,starsAfter:Int,spentFood:Long,replayed:Bool}` |
| `drawCostumeBundle` | 없음 | RPC `draw_costume_bundle`의 결과는 `{pet:PetState,draws:[{drawnCostume:String,rarity:Enum,starsAfter:Int}],spentFood:Long,replayed:Bool}`. Android 어댑터는 11개 결과를 `DrawResult.drops`에 순서대로 담는다. |
| `equipCostume` | `costume:String?`. null은 벗기기 | `{pet:PetState,replayed:Bool}` |
| `getRanking` | 읽기 요청 `{userId:Id}` | `{top:RankRow[],me:RankRow}`. 응답에 사용자 UUID를 노출하지 않는다. |

**먹이 주기 입력(①).** 잔액이 있으면 연속 탭을 즉시 접수한다. 탭 사이에 고정 대기시간을 두거나 급식 애니메이션 종료까지 입력을 막지 않는다. 각 탭은 별도 `requestId`, 같은 탭의 재전송은 같은 ID를 쓴다. 차감과 레벨·진화 확정은 기존 `feedPet` 응답을 따른다.

**성장.** 먹이 1개 차감 후 진행도를 1 올린다. 현재 레벨 L에서 진행도가 L+1에 도달하면 레벨을 올리고 진행도를 0으로 만든다. 알 1~5, 새끼 6~10, 해츨링 11~15, 성체 16 이상. Lv.6·11·16 진화 시 ①은 이전 단계에서 새 단계로 넘어가는 컷신과 기존 크기 증가 효과를 보여준다. 서버가 확정한 진화 한 건당 한 번 재생한다. 일반 레벨업은 별도의 ‘레벨업!’ 창으로 표시한다. 일반 레벨업이나 이미 표시한 요청의 재전송·재접속에서는 반복하지 않는다. 20 이후에도 레벨은 계속 오른다. 먹이 부족은 `INSUFFICIENT_FOOD`다.

**뽑기와 착용.** Lv.16 이상이며 잔액이 30개 이상일 때, 사용자별로 미보유 또는 0~2성인 스킨 중 한 종을 뽑는다. 단일 뽑기는 1회 30개, 묶음 뽑기는 11회 합계 300개다. 묶음은 각 추첨 직후의 성급으로 다음 후보와 등급 확률을 갱신한다. 11회 모두 성공하면 한 번에 차감하고 성공 횟수를 11 올린다. 남은 획득·승급 가능 횟수는 미보유 스킨당 4회, 보유 스킨당 (3−현재 성급)회로 합산한다. 0회면 `ALL_OWNED`, 1~10회에서 묶음을 요청하면 `DRAW_BUNDLE_UNAVAILABLE`이며 차감과 부분 지급은 없다. 같은 묶음 요청 ID를 다시 보내면 최초 11개 결과를 반환한다. 총 50종이며 SSR은 캐릭터 코스프레 10종(5%), SR은 판타지 캐릭터 15종(25%), R은 직업 옷 25종(70%)이다. 후보가 있는 등급만 남겨 기존 등급 확률 비율로 추첨하고, 선택된 등급 안에서 후보 스킨을 균등 추첨한다. 예를 들어 R 후보가 없으면 SSR은 5/30, SR은 25/30이다.

**성급과 표시.** 같은 스킨의 첫 획득은 0성, 두 번째부터 1성·2성·3성 순으로 자동 상승한다. 별도 업그레이드 버튼은 없다. 3성 스킨은 그 사용자의 다음 추첨에서 제외하고, 50종 모두 3성이면 차감 없이 `ALL_OWNED`를 반환한다. 0성은 기본 외형이다. 1~3성의 착용 이펙트는 스킨 등급(R·SR·SSR)과 성급을 함께 기준으로 선택한다. 같은 성급이라도 등급별 이펙트가 다르고, 같은 등급에서도 1·2·3성이 서로 다르다(총 9개 조합). 착용 중인 스킨이 승급하면 새 효과를 즉시 적용한다. 신규 획득은 미착용으로 지급하며 착용은 한 번에 한 종이다.

**저장과 호환.** 기존 [코스튬 코드 목록](../backend/supabase/migrations/20261206050000_costume_catalog.sql)의 보유·착용 코드와 성공 횟수를 보존한다. 기존 코드의 표시 예시는 다음과 같다. `SPROUT`는 현장반장 우왕이, `RIBBON`은 백설공주 우왕이, `STAR`는 아이언 우왕, `CROWN`은 우왕 전하다. 통합 앱은 50종의 스킨 이미지와 등급·성급별 착용 효과를 사용한다. 진화 컷신은 앱의 EvolutionView에서 재생한다. 서버는 추첨 시점의 사용자 상태에서 차감·신규 보유 또는 승급·성공 횟수·요청별 결과를 함께 확정한다. 동시 요청에도 3성을 넘지 않으며 재전송은 최초 결과를 반환한다. `rarity`는 SSR/SR/R, `starsAfter`는 이번 결과의 0~3성이다. 기존 실패 코드 `LEVEL_LOCKED / ALL_OWNED / INSUFFICIENT_FOOD / NOT_OWNED`와 묶음 전용 `DRAW_BUNDLE_UNAVAILABLE`을 사용한다.

**랭킹.** `RankRow{rank:Int,nickname:String,level:Long,progress:Long,stage:Enum}`. 레벨·진행도 내림차순으로 경쟁 순위(1, 2, 2, 4)를 부여한다. 같은 순위의 표시 순서는 NFC 닉네임 코드포인트 오름차순이다. 전체에서 순위를 매긴 뒤 첫 50명과 본인의 행을 별도 반환한다. 앱이 응답의 rank로 휘장을 정한다. 전체 순위 1·2·3위는 각각 `GOLD / SILVER / BRONZE`, 4~10위는 `TOP10`, 11위부터는 null이다. 목록과 내 순위 모두 닉네임 옆에 표시하고 조회 시 현재 순위로 갱신한다. 공동 10위 전원에 같은 휘장을 준다. 금·은·동은 등급이며 도안은 고정하지 않는다.

**연결 테스트.** Lv.5 진행도 5, 먹이 1개에서 `feedPet` 한 번 → 먹이 0, Lv.6, 진행도 0, BABY, `evolved=true`. 동일 requestId로 재호출해도 이 결과다. 별도 사례로 성체가 먹이 56개로 첫 뽑기에 성공하면 잔액 26, 성공 횟수 1, 다음 비용 30, 진행도 변화 0이다.

## 12  장소별 집계와 점검 후보

**③ 곽예찬의 SQL 집계 → ⑤ 권기찬의 Java 분석 → ① 정운형의 화면**. ③은 지점·시간대별 공식 응답 수를 제공하고, ⑤는 이 값을 사용해 분석 결과를 만든다. ② 이승찬이 지점·시간대·제출 경계 사례를 검증한다. 근거: AG-1~7, FB-4, FQ-1·FQ-2·FQ-2-1, NF-4·8.

| 연결 | 입력과 결과 |
|---|---|
| DB `getAnalysisInputs` | 입력 `{asOfDate:Date}`(KST 조회일, YYYY-MM-DD). 결과 `{samples:Sample[],feedbacks:FeedbackRow[],responseCounts:SlotResponseCount[]}`. 세 배열은 조회일과 직전 13일의 같은 DB 스냅샷에서 읽는다. |
| `Sample` | `{sensorNo:Int,measuredAt:Time,temperatureC:Num?,humidityRh:Num?}`. 센서·측정 시각별 고유 환경 표본. |
| `FeedbackRow` | `{feedbackId:Id,sensorNo:Int,collectionDate:Date,slotStartHour:Int,feltTemp:Enum,feltHumidity:Enum,issues:Enum[]}`. 승인 글마다 한 행이다. 근거 수집과 조인해도 같은 의견을 여러 번 세지 않는다. 본문 메모나 사용자 식별값은 집계에 필요하지 않다. |
| `SlotResponseCount` | `{sensorNo:Int,slotStartHour:Int,responseN:Int,needsFeedback:Bool}`. 등록 센서 34곳 × 시간대 8개(총 272행)의 모든 조합을 한 행씩 반환한다. 글이 없는 조합은 `responseN=0, needsFeedback=true`다. |
| 분석 `aggregateSites` | ⑤의 Java 함수에 같은 `asOfDate`와 `samples, feedbacks, responseCounts`를 전달한다. 센서·시간대별 SQL의 `responseN`을 `SiteSlot.responseN`과 불편 비율의 분모로 그대로 사용한다. 온습도 중앙값·표본 수, 불편 수·발생 일수·비율·상위 항목 및 후보 상태는 이 함수에서 계산한다. 결과 `SiteSlot[]`는 센서 번호·구간 순이다. |

**공통 SQL 집계.** ③은 `asOfDate`를 받는 내부 SQL 조회 한 곳에서 센서·시간대별 `responseN`과 `needsFeedback = (responseN < 10)`을 계산한다. 기간은 KST 수집일 `asOfDate−13일`부터 `asOfDate`까지 양끝을 포함한다. 운영에 승인·저장된 고유 `feedbackId` 하나가 응답 1건이다. 게시판 직접 작성·의뢰 경유·기존에 먹이 0개로 저장된 유효 글도 포함한다. 근거 UUID를 여러 개 연결한 글도 한 번 센다. 제출 전후 수치, 분석 입력, 의뢰 목록, 자동 안내 재확인은 같은 조회를 사용한다.

**`SiteSlot`** = `{sensorNo:Int,slotStartHour:Int,tempMedian:Num?,humidityMedian:Num?,tempN:Int,humidityN:Int,responseN:Int,uncomfortableN:Int,discomfortRate:Num?,distinctDiscomfortDays:Int,status:Enum,topIssues:IssueCount[]}`. `IssueCount{issue:Enum,count:Int}`. 등록된 34곳 × 8구간을 포함해 0건과 조회 실패를 구분한다.

- KST 00~03, 03~06, 06~09, 09~12, 12~15, 15~18, 18~21, 21~24시. 앞 경계 포함, 뒤 경계 제외. 환경 표본은 `measuredAt`, 의견은 근거의 실제 `collectedAt`에서 확정한 수집일·시간대에 한 번 집계한다. 제출 시각은 게시글 정렬에 쓴다.
- 온습도는 각각 null과 오류값을 제외한 중앙값·표본 수를 계산한다. 짝수 개는 가운데 둘의 평균이다. 31·32 온습도는 통계에서 제외한다. 표본 0개면 해당 중앙값 null.
- 체감 온도 또는 체감 습도가 OK 외이거나 NONE 외 불편을 하나라도 선택한 응답은 불편 1건이다. 비율은 `uncomfortableN / responseN`(0~1), 화면만 %로 표시한다. 응답 0건이면 null이다.
- `needsFeedback=true`(응답 <10) → `INSUFFICIENT`. 그 외에는 불편 비율 ≥0.5이며 불편이 발생한 KST 날짜 ≥3일 → `CANDIDATE`. 나머지는 `NORMAL`. 상위 불편 항목은 NONE을 빼고 빈도 순 최대 3개, 같은 횟수면 §09의 선택지 순서(그늘 없음 → 바람 강함 → 냄새 → 앉을 곳 없음 → 기타)로 먼저 정렬한 뒤 최대 3개를 표시한다.

**환경 개선 게시판.** 일반 화면은 `getFeedbackFeed(sensorNo?, slotStartHour?, issue?, ascending, cursor?)`로 조회한다. 센서·수집 시간대는 각각 전체 또는 하나를 선택한다. 최신순이 기본이며 오래된순도 선택할 수 있다. RPC `get_feedback_feed_v2`는 수집일, 시간대, 제출 시각, 글 ID 순으로 비교하며 모든 키에 선택한 정렬 방향을 적용한다. 응답은 `{posts: Entry[], hasMore: Bool, dayCounts: Map<Date, Long>}`이며 한 페이지는 최대 30건이다. 앱의 Entry는 sensorNo·siteName·collectionDate·slotStartHour와 BoardPost를 담는다. 마지막 글의 네 키를 커서로 사용해 다음 페이지를 이어 읽는다. 날짜 제목 아래 글마다 센서·수집 시간대·제출 시각·확정 근거 건수를 표시한다. 다른 학생의 글을 누르면 체감 온습도, 불편 종류, 메모 전문과 근거 건수를 볼 수 있다. 사진은 목록에 “근거 1건 · 사진 1장”으로 표시하고 상세에서 열고 확대한다.

**날짜별 의견 수.** `p_issue=null`은 전체, `NONE`은 ‘개선 필요 없음’이며 나머지 선택값은 §09의 불편 유형이다. SQL은 센서·수집 시간대·불편 유형을 모두 만족하는 글을 수집일별로 센다. `dayCounts`는 YYYY-MM-DD 키와 건수로 구성된 JSON 객체다. 날짜 제목(예: 2026-12-11 수집) 옆에 ‘의견 8건’처럼 해당 날짜의 전체 일치 건수를 표시한다. 한 글의 근거·불편 항목이 여러 개여도 한 건이다. 커서·정렬 방향·읽은 페이지 수는 총수를 바꾸지 않는다. 필터를 바꾸면 첫 페이지부터 다시 조회한다.

기존 `getFeedbackBoard({sensorNo,slotStartHour,collectionDate?}) → {asOfDate,siteName,summary,days}`는 별도 조회로 유지된다. 일반 게시판은 수집일별 제목으로 날짜를 구분한다. 기존 조회의 BoardDay는 collectionDate·posts, BoardPost는 feedbackId·submittedAt·evidenceCount·feltTemp·feltHumidity·issues·memo·photoUrl을 제공한다. 사진이 없는 글의 photoUrl은 null이다. 어댑터는 동일 스냅샷의 분석 입력을 aggregateSites에 전달해 summary를 만든다.

점검 판정에는 의뢰 경유·직접 제출·의뢰 종료 뒤의 유효 의견을 똑같이 반영한다. 게시판의 ‘환경 개선 결과’에서 지점·시간대별 상태(점검 후보·일반·판단 자료 부족), 최근 14일 응답 수·불편 비율·주요 불편을 확인한다. 지점 상세 표에는 온습도 중앙값과 표본 수도 표시하고, 8개 시간대의 온도 중앙값(점·선)과 불편 비율(막대)을 그래프로 보여준다. 불편 발생 일수는 후보 판정에 사용한다. 게시판의 글 필터와 수집일별 건수는 이 14일 집계에 영향을 주지 않는다.

**우왕이의 현장 의뢰.** `getFieldQuests({}) → {asOfDate:Date,quests:Quest[]}`, `Quest{sensorNo:Int,slotStartHour:Int,responseN:Int}`. ③의 어댑터는 공통 SQL 집계 행을 읽고, ⑤의 의뢰 선택 로직이 `needsFeedback=true`인 행을 `Quest`로 반환한다. `Quest.responseN`은 같은 행의 값이다. 0~9건일 때 의뢰가 열리고, 10건에 도달하면 종료된다. ①은 의뢰가 있는 센서를 지도에 표시한다. 현재 KST 시간대의 의뢰 중 폰 GPS에서 설치 좌표까지 50m 이하인 가장 가까운 한 곳만 자동 안내한다. 같은 거리면 작은 센서 번호를 우선한다. GPS 없음·대상 없음이면 자동 안내를 생략한다.

자동 안내 전 `claimQuestPrompt({userId:Id,collectionDate:Date,sensorNo:Int,slotStartHour:Int}) → {show:Bool,responseN:Int}`를 호출한다. ③은 같은 센서·시간대의 제출과 안내 요청을 차례로 처리한다. 당일·현재 시간대와 안내 키를 검사하는 트랜잭션 안에서 공통 SQL 집계의 최신 `responseN`과 `needsFeedback`을 읽고, 의뢰가 유효한 경우에만 사용자·날짜·지점·시간대 키를 최초 확보한다. 사용 기기에 관계없이 유효한 의뢰의 같은 키를 최초로 확보한 요청만 `show=true`다. 같은 사용자가 폰 B에서 처음 요청하면 B가 true이고, 이후 폰 A에서 같은 키로 요청하면 A는 false다. 동시 요청도 한 건만 true이며, 종료된 의뢰는 첫 요청이어도 false다. 안내 문구에는 실제 `responseN`을 넣는다. 예를 들어 점심시간 응답이 2건이면 “이곳은 점심시간 이용 후기가 2건뿐이야. 잠깐 쉬기에 어땠어?”라고 표시한다. 의뢰를 눌러 피드백 화면을 열면 센서와 3시간대를 직접 고른다. 50m는 자동 안내에만 적용하고, 제출과 보상은 §09를 따른다.

**후순위 공용 API 5.** 분석 스크립트만 `GET /sensor/api/history`를 사용한다(§03과 같은 호스트). 헤더 `X-API-Key: <팀 키>`, 쿼리 `sensor,start` 필수, `end,mode,limit,cursor` 선택. 응답 `rows[]`의 `time,timestamp,sensor,mode,temp,co2,rssi,mac,sender`와 `next_cursor`를 사용한다. 한 센서·최대 7일·페이지 최대 5,000행, 키당 분당 30회. 401은 키, 400은 요청 확인, 429·503은 Retry-After 초 뒤 재시도한다.

## 13  실패 처리와 공통 검증 사례

**DB 메서드의 오류.** 입력 타입·범위·선택지 오류는 `INVALID_INPUT`, 이미 쓴 ID에 다른 입력을 보낸 경우는 `ID_CONFLICT`다. 앱이 처리할 업무 오류는 §08·09·11에 정의했다. DB 연결 실패는 `DB_UNAVAILABLE`로 같은 ID로 재시도한다. 쓰기 응답 유실은 성공 여부가 불분명하므로 결과 확인도 같은 ID로 한다. 읽기 실패는 캐시 또는 재시도 안내를 표시한다.

**재시도 규약.** 변경 성공 결과와 요청 지문(사용자·작업 종류·입력)을 함께 보관한다. 같은 요청이 성공했으면 잔액·기간을 다시 검사하기 전에 기존 결과를 반환한다. 등록 요청도 같은 원리로 중복 생성을 막는다. 재생 응답의 잔액은 최초 커밋 당시 값일 수 있어, 현재 잔액은 `getUserState`로 확인할 수 있다. 먹이 주기·뽑기·착용 화면은 재생 응답(`replayed=true`)의 pet을 적용하지 않고 `getUserState`로 현재 잔액·펫 상태를 다시 읽는다. 변경 응답을 적용한 뒤 그보다 먼저 보낸 상태 조회 응답이 도착하면 버리고 다시 조회하며, 계정을 바꾼 뒤 도착한 응답은 적용하지 않는다. 임의의 보상액·현재 레벨을 클라이언트 쓰기 인자로 받지 않는다. 의뢰 자동 안내는 §12의 사용자·안내일·센서·시간대 키를 사용하며 이미 확보한 키의 후속 응답은 show=false다.

| 통합 시나리오 | 기대 결과 |
|---|---|
| 같은 10초에 본인에게 새 유효 측정인 A·B 수신. A −55 dBm·40m, B −72 dBm·12m | 두 센서의 최신 유효 측정은 저장 대상이며 GPS 거리가 짧은 B만 기여 1회다. A 마커를 열어도 같다. GPS 없음은 0회다. |
| 같은 10초에 A(5m)는 본인이 이미 인정받은 측정의 반복 광고, B(12m)는 본인에게 새 유효 측정 | 펫은 A의 마지막 실제 수신값·시각을 표시하고 개인 기여는 B만 1회다. 둘 다 이미 인정받은 측정이면 펫은 A를 표시하고 기여는 0회다. 팀 DB 응답을 지연시켜도 펫이 먼저 바뀌고 먹이 잔액은 저장 성공 응답 후 1초 이내에 반영된다. |
| 31번 원시 온습도 0, eCO₂ 715, 유효 시각·신호 | 공용 요청 0, 팀 운영 DB 온습도 null, 고유 측정 +1. 후보면 기여 +1. 펫은 기본 상태. |
| 같은 계정 두 폰에서 [0,10)초를 먼저 확정한 뒤 [5,15)초 또는 [10,20)초 제출 | 서로 다른 유효 측정이라고 할 때 앞 사례의 후속 기여·보상은 0, 뒤 사례의 후속 기여는 1회다. |
| 같은 센서의 direct·mobile 측정 시각 동일 / 불편 4종 각각 2건 | 지도에는 mobile 행, 집계에는 정해진 선택지 순으로 처음 3종을 표시한다. |
| 같은 collectionId를 DB 타임아웃 후 재전송 | 데이터·첫 수집·누적 지급은 각각 한 번, 식별자·공용 id 유지. |
| 오늘 일반 잔여 4, 오늘 해당 센서 첫 기여 | 첫 수집 5 + 누적 3 = 8개. 일반 잔여 0. 음영 잔여는 유지. |
| 12~15시 근거 0/1/10/20/29/30/59/60/89/90건. 같은 날 18시 다른 곳에서 제출 | 0건은 사진이 있어도 거절한다. 근거가 1건 이상이면 모든 사례에서 사진 없이 20개, 사진 1장과 함께 30개다. 다음 날 신규 제출은 거절한다. |
| 같은 사용자의 같은 묶음을 두 폰에서 제출하거나 이미 성공한 UUID를 자정 뒤 재전송 | 게시글·응답·지급은 한 번이다. 같은 UUID는 최초 결과, 다른 UUID의 같은 묶음은 거절한다. 35건으로 확정한 뒤 더 수집해도 글은 35건이다. |
| 21~24시 근거 1건 + 사진 1장 | 먹이 30개. 같은 요청을 재전송해도 글·사진 각 1개, 지급 1회다. 다른 닉네임에서 “근거 1건 · 사진 1장”과 사진을 본다. |
| 같은 학생이 12~15시에 센서 5곳에서 각각 1건 수집 후 당일 18시에 각 센서에 사진 없는 글 제출 | 글 5건·먹이 100개. 같은 센서의 같은 시간대에 다시 쓰면 거절한다. 같은 센서의 15~18시에도 근거가 있으면 별도 글을 쓸 수 있다. |
| 의뢰 응답 9→10, 불편 4건 / 의뢰 종료 뒤 게시판에서 불편 2건 추가 | 10건에 의뢰 종료·일반. 총 12건 중 불편 6건이 서로 다른 3일 이상이면 환경 개선 결과의 해당 센서·시간대에 점검 후보를 표시한다. 의뢰 안내 50m는 포함, 50m 초과는 제외하며 같은 안내 키는 한 번이다. |
| 한 지점·시간대 응답 9건에서 서로 다른 학생의 유효 글 두 건이 동시 제출됨 | 먼저 확정된 글은 9→10, 다음 글은 10→11이다. 첫 글 재전송은 9→10을 다시 반환한다. 이후 추가 변동 없이 조회하면 게시판 필터를 바꿔도 환경 개선 결과의 응답 수는 11건, 의뢰 목록에서는 제외, 새 안내 요청은 `show=false, responseN=11`이다. |
| 각각 별도 사례로 공동 2위 두 명 / 공동 10위 두 명 / 11위 | 공동 2위는 모두 은, 공동 10위는 모두 TOP10, 11위에는 휘장이 없다. 목록과 내 순위의 표시가 같다. |
| 잔액 1에서 두 폰이 서로 다른 먹이 주기 요청 | 하나만 성공, 다른 하나는 먹이 부족. 잔액 0, 진행도 증가 총 1회(레벨업 시 진행도 초기화). |
| 10건 중 불편 5건, 서로 다른 3일 / 9건 중 불편 9건 | 첫 경우 CANDIDATE, 둘째 INSUFFICIENT. 센서 습도 결측은 응답 분모에 영향을 주지 않는다. |
| 모의 BLE 입력을 테스트 모드로 실행 | 운영 업로드·운영 측정·먹이·랭킹 변경 모두 0. 테스트 전용 공간에서 흐름을 검증한다. |

**첫 공동 시연.** 신규 닉네임으로 한 일반 센서에서 같은 KST 3시간대에 30개 구간을 인정받는다(시연 중 지역 변동 없음). 수집 먹이 23개(첫 5개 + 6 × 3개), 사진 없이 피드백 1건 제출 후 43개다. 같은 수집·피드백을 재전송해도 43개다. 다른 폰에서 같은 닉네임으로 접속해 잔액과 게시글 1건을 확인한다. 두 폰의 deviceId는 서로 다르다.

## 14  모듈 간 저장 키와 결과 코드

이 표는 Firebase 컬렉션 또는 SQL 테이블에 대응시킬 수 있는 **논리적 키**다. 실제 DB 제품·물리적 데이터 구조는 DB 담당자가 정한다. 업무 규칙의 계산은 한 곳에서 호출하고, 운영 앱에서 이미 저장한 참여·피드백·지급 기록은 수정하거나 삭제하지 않는다. 14일 응답 수는 ③의 SQL에서, 중앙값·불편 분석·점검 후보는 ⑤의 Java에서 계산한다(§12).

| 논리 데이터 | 유일성 및 사용 목적 |
|---|---|
| 사용자 / 펫 | 사용자 PK `userId`, 정규화한 `nickname` 고유. 사용자당 펫 하나. 최신 잔액과 진행도를 변경 결과와 함께 읽는다. |
| 환경 측정 / 센서별 건수 | `(sensorNo, measuredAt)` 고유. 새 유효 측정은 한 번만 센다. 3시간 경계마다 직전 구간의 센서별 건수와 새 구간의 하위 5곳을 확정한다. |
| 개인 수집 기록 | `collectionId` 고유. 사용자·구간·측정·후보·승인·수집 시간대의 확정 지역·공용 경로·공용 id·저장 시각을 보존한다. 한 구간에 비후보 기록도 여러 건 있을 수 있다. |
| 인정된 기여 / 일일 최초 | `(userId,windowId)`, `(userId,sensorNo,measuredAt)` 각각 기여 최대 1회. `(userId,sensorNo,KST 수집일)`은 첫 보상 최대 1회. 폰이 다르면 §07의 겹침 검사도 함께 적용한다. |
| 피드백 / 근거 | `feedbackId` 고유, `(userId,collectionDate,sensorNo,slotStartHour)` 고유. 의견과 함께 제출 시각, 확정 근거 수, 연결 `(feedbackId,collectionId)` 전체와 선택한 사진 키(최대 1개)를 저장한다. 참여 기록의 실제 수신 시각을 보존한다. |
| 일일 피드백 먹이 / 현장 의뢰 안내 | `(userId,KST 제출일)`의 피드백 실제 지급 합계. 총 지급량과 전체 글 수에는 일일 상한이 없다. 의뢰 자동 안내는 `(userId,KST 안내일,sensorNo,slotStartHour)`별 한 번이다. |
| 지급 이력 | `(참여 UUID,reason)` 고유. `userId,reason,food,grantedAt`과 관련 참여 UUID를 저장한다. |
| 성장·장식 변경 / 재전송 | `(userId,requestId)`별 입력 지문·처리 결과 고정. `(userId,costume)` 고유. 스킨별 성급 0~3을 저장한다. 착용은 사용자당 최대 1종. |

**`Grant`** = `{reason:Enum,food:Int}`. `FIRST_SENSOR_DAY` 5개, `NORMAL_FIVE` 3개, `SHADOW_FIVE` 10개, `FEEDBACK`은 §09의 사진 첨부 여부에 따른 실제 지급량. 한 수집의 배열에는 첫 보상과 해당 지역 5회 보상이 함께 들어갈 수 있다. 실제 지급이 없으면 빈 배열이다. 화면은 새로 받은 보상 합계와 사유를 2초간 표시한다.

**`FeedbackResult`** = `{feedbackId:Id,sensorNo:Int,collectionDate:Date,slotStartHour:Int,submittedAt:Time,evidenceCount:Int,todayCount:Int,awardedFood:Int,dailyFeedbackFoodGranted:Int,responseBefore:Int,responseAfter:Int,grants:Grant[],foodBalance:Long,replayed:Bool}`. `todayCount`는 원래 제출일의 성공 글 수, `awardedFood`는 이번 실제 지급량, `dailyFeedbackFoodGranted`는 반영 직후 당일 피드백 먹이 누계다. 이 누계는 표시·기록용이며 다음 글의 지급액을 줄이지 않는다. 집계의 분모가 0이면 비율은 null이다.

**공통 테스트 더블.** 각 브랜치는 §06의 저장 요청·성공 응답, §09의 연결 피드백, §10의 조회 응답을 그대로 고정 입력으로 써도 된다. 통합할 때는 §13의 순서로 테스트 공간을 사용한다. 후순위 API 5, 기침 연출·배고픔 알림·그래프는 필수 경로 완주와 독립적으로 구현한다.


**배포 확인 범위.** 이 문서의 DB 동작은 통합본의 마이그레이션을 기준으로 한다. 스킨 복구 SQL만으로는 수집·피드백 보상과 음영 구간의 배포를 확인할 수 없다. 운영 적용 여부는 배포 이력과 실제 함수 정의에서 확인한다.
