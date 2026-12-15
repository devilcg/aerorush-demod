<!-- 아날로그 FPV를 DJI 고글로: 5.8GHz 아날로그 FPV 영상을 Wi-Fi SDR 동글(RTL8812BU)로 받아
     폰에서 소프트웨어로 복조해, 아날로그 수신기나 캡처카드 없이 DJI 고글 2에서 아날로그 FPV를 봅니다. -->
# Wi-Fi SDR로 아날로그 FPV — 소프트웨어 5.8GHz 복조기 (AERORUSH demod)

[English](README.md) · **AERORUSH FPV** (천안 · 아산 FPV 드론 동호회)

**싸구려 Wi-Fi SDR 동글(RTL8812BU) 하나로 5.8GHz 아날로그 FPV 영상을 받아서, 폰에서 전부 소프트웨어로 복조**합니다.
FM 복조 → NTSC 동기·라인 → 컬러 → **DJI 고글 2**에 송출(Virtual Flight). **아날로그 수신기도, 캡처 카드도 필요 없어요.**

> ## ⚡ v0.1.9부터 화질 대폭 개선
> 디코더가 **두 필드를 위빙(weave)** 해서 세로 풀 해상도 프레임을 만들어요. 기존엔 한 필드(세로 절반)만 써서
> 고글 720p에서 뭉개졌는데, 이제 세로 디테일이 약 2배(실측 3.74배)로 늘어 **선명**합니다.
> *Picture → Full resolution (weave)* 토글(기본 켜짐). 빠른 모션에서 콤빙이 보이면 끄세요.

## 📲 앱 받기

**최신 안드로이드 앱:** **[Releases → aerorush-fpv.apk](https://github.com/devilcg/aerorush-demod/releases/latest)**

안드로이드 11 이상, OTG 지원 폰이면 됩니다. (아이폰·아이패드는 불가)

## 🛒 하드웨어 구매 리스트

| 부품 | 설명 | 링크 |
|---|---|---|
| **RTL8812BU Wi-Fi SDR 동글** | 5.8GHz 아날로그 영상 수신. **반드시 RTL8812BU 칩** + **USB 3.x 연결** 필요 | [알리익스프레스](https://ko.aliexpress.com/item/1005007123363018.html) |
| **USB-C 허브** (UGREEN Uno 6-in-1) | 폰 하나에 SDR·고글 동시 연결 + 전원. **USB-A 포트가 USB 3.2(10Gbps)** 인 게 핵심 | [UGREEN](https://kr.ugreen.com/products/uno-6-in-1-usb-c-hub-10gbps-4k60hz-100w) |
| **USB-C ↔ USB-A 케이블** | DJI 고글 2 연결용 (고글 USB-C ↔ 허브 USB-A) | — |
| **DJI 고글 2 / Integra** | 보유 중인 것으로. **루팅 필요 없음** | — |
| **안드로이드 폰** | OTG 지원, 안드로이드 11+ | — |

**UGREEN Uno 6-in-1 허브 사양:** USB-A **10Gbps(USB 3.2 Gen 2)** × 2, USB-C 10Gbps × 2, HDMI 4K@60Hz, PD 100W 입력(약 85W 패스스루, 15W는 허브 포트용).
→ FPV 용도로는 **USB-A 2개**(SDR 동글 + 고글)와 **PD 충전**만 쓰면 됩니다. 꼭 이 모델이 아니어도 되지만 **USB-A가 반드시 USB 3.2(10Gbps)** 여야 해요.

> ⚠️ **USB-A가 USB 3.2(파란색/SS 표시)인지 꼭 확인하세요.** SDR 동글은 40 MS/s IQ 데이터를 받기 때문에
> **USB 2.0 허브로는 대역폭이 모자라** 영상이 끊기거나 안 나옵니다. "USB 3.0/3.1/3.2", "5Gbps/10Gbps", "SuperSpeed"
> 표기가 있어야 하고, "USB 2.0"이라고 적힌 저가 허브는 피하세요.

> 💡 왜 허브가 필요한가: 폰 USB-C 포트는 하나인데 **SDR 동글과 고글을 동시에** 꽂아야 하고, 둘 다 전력을 먹어서
> 폰 배터리만으론 부족할 수 있어요. PD 충전까지 되는 허브로 전원을 받쳐주면 안정적입니다.

## 🔌 연결

```
                     ┌─ USB-A ── RTL8812BU SDR 동글 (+ 5.8GHz 안테나)
폰 ── USB-C ── [허브] ├─ USB-A ──(USB-C↔USB-A 케이블)── DJI 고글 2
                     └─ USB-C(PD) ── 충전기 (선택, 권장)
```

- 고글 2는 **고글 쪽 USB-C ↔ 허브 쪽 USB-A** 케이블로 연결합니다.
- 연결 후 **고글에서 더보기 › DJI Virtual Flight** 를 먼저 켜세요.

## 🚀 사용법

1. 앱 설치 → **SDR 동글** 꽂기 → 앱에서 **채널 스캔/선택** (스펙트럼으로 신호 확인 가능)
2. **고글 연결** → 고글에서 **DJI Virtual Flight** 켜기 → 앱의 **DJI 탭**에서 송출 시작
3. 비행! 영상은 **갤러리(DCIM/AERORUSH)** 로 녹화할 수 있고, **DJI 탭 → View recordings** 로 바로 열립니다.

## ⚙️ 화질·설정 팁

- **Picture 탭**: Comb filter(색분리), Smooth lines(라인 보간), **Full resolution(위빙)** — 기본 켜짐
- **DJI 탭**: 고글 화면 비율(4:3/16:9), 스트림 해상도(720p 권장), 녹화
- 신호가 약하면(흑백·지직) → **VTX/카메라 전원**부터 확인(전압 새그), 안테나 방향·거리 점검

## 📂 관련 프로젝트

- **디코더 엔진:** [fpvDROID 포크 (goggles2-output)](https://github.com/devilcg/fpvDROID/tree/goggles2-output)
- **UVC 수신기 버전(캡처 라우트):** [goggles2-android-bridge](https://github.com/devilcg/goggles2-android-bridge) — SDR 대신 아날로그 OTG 수신기를 쓰는 자매 앱

---
Made by **AERORUSH FPV** · 천안·아산 FPV 드론 동호회
