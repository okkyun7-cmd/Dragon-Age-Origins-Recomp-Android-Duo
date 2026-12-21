package dev.daorecompandroid.duo;

import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.Locale;

/**
 * The game's options (PLAN 7.7, Phase 9, 10.1): each one a file in the files directory
 * that the native side reads as the game starts. The live ones are also taken at once
 * when the options panel changes them ({@link NativeBridge#applyOption}); the others from
 * the next start.
 */
final class Options {

    private static final String TAG = "Warden";

    /** One option: its file, its title, and its values with what each is called. */
    static final class Option {
        final String file;
        final String title;
        /** Fixed but for the Vulkan driver row's, the packages imported (VulkanDrivers). */
        String[] values;
        /** The value as the panel's row shows it. */
        String[] labels;
        /** A sentence on each value, under the panel's list. */
        String[] details;
        /** The value without a file. */
        final String defaultValue;
        /** Taken while the game runs; otherwise from the next start. */
        final boolean live;
        /**
         * The owner (2026-11-04): a section's header - a row that opens and closes its
         * group's rows (its file holds "open" or "closed": the panel's own, the game's
         * nothing).
         */
        boolean section;
        /** The section's file this option is shown under, or null. */
        String group;
        /**
         * PLAN 10.21: a row that does something when chosen (A, or a tap) rather than hold a
         * value - nothing is written for it.
         */
        boolean action;

        Option(String file, String title, String defaultValue, boolean live,
               String[] values, String[] labels, String[] details) {
            this.file = file;
            this.title = title;
            this.defaultValue = defaultValue;
            this.live = live;
            this.values = values;
            this.labels = labels;
            this.details = details;
        }

        Option asSection() {
            section = true;
            return this;
        }

        Option inGroup(String sectionFile) {
            group = sectionFile;
            return this;
        }

        Option asAction() {
            action = true;
            return this;
        }

        int indexOf(String value) {
            for (int i = 0; i < values.length; i++) {
                if (values[i].equals(value)) {
                    return i;
                }
            }
            return 0;
        }
    }

    static final Option[] ALL = {
        new Option("frame-rate", "프레임 레이트", "60", true,
                new String[] {"30", "45", "60", "120"},
                new String[] {"30 fps", "45 fps", "60 fps", "120 fps"},
                new String[] {
                    "게임 기본 30fps(60Hz VBlank 2회당 1프레임). 프레임 생성 시 게임 15fps + 생성 프레임.",
                    "완료되는 즉시 표시하며 최대 45fps로 제한합니다. 프레임 생성 시 게임 22.5fps.",
                    "GPU 성능에 맞춰 최대 60fps. 프레임 생성 시 게임 30fps + 생성 프레임으로 60fps 출력.",
                    "GPU 성능에 맞춰 최대 120fps. 프레임 생성 시 게임 60fps + 생성 프레임.",
                }),
        new Option("upscaling", "업스케일링", "bilinear", true,
                new String[] {"bilinear", "fxaa", "fsr", "cas"},
                new String[] {"바이리니어", "FXAA", "FSR 1", "CAS"},
                new String[] {
                    "기본 바이리니어 확대: 가장 부드럽고 가볍습니다.",
                    "바이리니어 확대 + NVIDIA FXAA 3.11 계단 현상 완화.",
                    "AMD FidelityFX Super Resolution 1: 선명도가 높고 GPU 부담이 적습니다.",
                    "AMD FidelityFX CAS: 확대 후 샤프닝 적용.",
                }),
        new Option("aspect", "화면 비율", "16:9", false,
                new String[] {"16:9", "4:3"},
                new String[] {"16:9", "4:3 (실험적)"},
                new String[] {
                    "와이드스크린(16:9): 기본 화면 비율.",
                    "실험적 4:3 비율 및 HUD(1280×960 등 4:3 화면용). 16:9 화면에서는 좌우 검은 여백이 표시됩니다.",
                }),
        new Option("resolution", "렌더링 해상도", "1280x720", false,
                new String[] {"960x540", "1280x720", "1360x768", "1600x900", "1920x1080",
                    "2560x1440", "640x480", "960x720", "1280x960", "1440x1080"},
                new String[] {"960x540", "1280x720", "1360x768", "1600x900", "1920x1080",
                    "2560x1440", "640x480", "960x720", "1280x960", "1440x1080"},
                new String[] {
                    "960×540 렌더링 후 업스케일: 가장 빠르고 높은 프레임 확보에 유리합니다.",
                    "게임 원본 1280×720 렌더링 후 업스케일링 설정대로 출력합니다.",
                    "1360×768 렌더링: 720p보다 약간 더 선명합니다.",
                    "1600×900 렌더링: 고해상도(GPU 부하 증가).",
                    "1920×1080 네이티브 렌더링: 가장 선명하지만 GPU 부하가 큽니다.",
                    "2560×1440 다운샘플링: 고성능 기기용.",
                    "4:3 640×480(SD): 가장 빠르며 부드럽습니다.",
                    "4:3 960×720: 4:3 표준 해상도.",
                    "4:3 1280×960: 4:3 화면 네이티브 해상도.",
                    "4:3 1440×1080: 고성능 기기용.",
                }),
        new Option("fov", "시야각 (FOV)", "91", true,
                new String[] {"80", "85", "91", "95", "100", "105", "110", "115", "120"},
                new String[] {"80°", "85°", "91° (기본값)", "95°", "100°", "105°", "110°",
                    "115°", "120°"},
                fovDetails("탐험·전투 등 일반 플레이 중 시야각.")),
        new Option("fov-conversation", "대화/컷신 시야각", "91", true,
                new String[] {"80", "85", "91", "95", "100", "105", "110", "115", "120"},
                new String[] {"80°", "85°", "91° (기본값)", "95°", "100°", "105°", "110°",
                    "115°", "120°"},
                fovDetails("대화 및 컷신 카메라 시야각.")),
        new Option("fsr3", "FSR 3.1", "off", false,
                new String[] {"off", "quality", "balanced", "medium", "performance", "ultra"},
                new String[] {"끄기", "품질", "균형", "균형+", "성능", "초고성능"},
                new String[] {
                    "FSR 3.1 미사용: 렌더링 해상도 + 업스케일링 설정으로 출력(가장 가벼움).",
                    "1280×720 렌더링 후 FSR 3.1로 1080p 재구성: 가장 선명하지만 GPU 부하 큼.",
                    "1120×630 렌더링 후 1080p 재구성.",
                    "1040×585 렌더링 후 1080p 재구성(RP Duo 일반 모드 추천: 균형급 화질 + 프레임 여유).",
                    "960×540 렌더링 후 1080p 재구성: 성능과 화질 균형.",
                    "640×360 렌더링 후 1080p 재구성: 가장 빠르지만 화면과 HUD가 부드러워짐.",
                }),
        new Option("motion-blur", "모션 블러", "off", true,
                new String[] {"off", "low", "high"},
                new String[] {"끄기", "약함", "강함"},
                new String[] {
                    "모션 블러를 사용하지 않습니다.",
                    "FSR 3.1 모션 벡터 기반 약한 카메라 모션 블러.",
                    "FSR 3.1 모션 벡터 기반 강한 카메라 모션 블러.",
                }),
        new Option("dof", "대화 피사계 심도 (DoF)", "off", true,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기"},
                new String[] {
                    "대화/컷신 배경 흐림 효과를 사용하지 않습니다.",
                    "대화 및 컷신에서 인물을 선명하게, 배경을 흐리게 처리합니다(FSR 3.1 필요).",
                }),
        new Option("fsr3-sharpen", "FSR 3.1 샤프닝", "on", false,
                new String[] {"on", "off"},
                new String[] {"켜기", "끄기"},
                new String[] {
                    "FSR 3.1 자체 RCAS 샤프닝 패스를 적용합니다.",
                    "샤프닝 패스 생략: 약간 부드러워지지만 FSR 3.1 성능이 약 2% 향상됩니다.",
                }),
        new Option("frame-generation", "프레임 생성", "off", false,
                new String[] {"off", "lossless", "lossless-balanced", "lossless-performance",
                    "fsr3"},
                new String[] {"끄기", "Lossless 2x", "Lossless 2x (균형)", "Lossless 2x (고속)",
                    "FSR 3.1 2x"},
                new String[] {
                    "프레임 생성 없이 게임 원본 프레임만 출력합니다.",
                    "Lossless Scaling 2x 품질 모드(Lossless.dll 필요). GPU 비용이 가장 큽니다.",
                    "Lossless Scaling 2x 균형 모드(Lossless.dll 필요).",
                    "Lossless Scaling 2x 고속 모드(Lossless.dll 필요): GPU 부담 약 3ms로 가장 가벼움.",
                    "FSR 3.1 자체 프레임 생성(FSR 3.1 켜짐 필요): HUD를 유지하며 중간 프레임 생성.",
                }),
        new Option("colour", "색감", "accurate", true,
                new String[] {"accurate", "vivid"},
                new String[] {"정확함", "선명함 (Vivid)"},
                new String[] {
                    "게임 원본 10비트 색감 그대로 출력합니다.",
                    "Display-P3 광색역으로 채도를 확장해 더 화사하게 표시합니다.",
                }),
        new Option("hdr", "HDR", "off", true,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기"},
                new String[] {
                    "표준 SDR 출력.",
                    "HDR10 출력: 하이라이트를 패널 최대 밝기까지 확장합니다.",
                }),
        new Option("hdr-white", "HDR 기준 밝기", "200", true,
                new String[] {"150", "200", "250", "300"},
                new String[] {"150 nits", "200 nits", "250 nits", "300 nits"},
                new String[] {
                    "HDR 흰색 기준 150 nits: 차분하며 하이라이트 여유가 가장 큽니다.",
                    "HDR 흰색 기준 200 nits: 표준 참조 밝기.",
                    "HDR 흰색 기준 250 nits: 밝게 표시.",
                    "HDR 흰색 기준 300 nits: 가장 밝음.",
                }),
        new Option("shadows", "동적 그림자", "on", true,
                new String[] {"on", "off"},
                new String[] {"켜기", "끄기"},
                new String[] {
                    "게임 기본 동적 그림자 사용.",
                    "동적 그림자 끄기: GPU 부하가 크게 줄어 프레임이 약 15% 향상됩니다.",
                }),
        new Option("post-processing", "포스트 프로세싱", "on", true,
                new String[] {"on", "off"},
                new String[] {"켜기", "끄기"},
                new String[] {
                    "게임 기본 포스트 프로세싱(블룸·안개·색보정) 사용.",
                    "포스트 프로세싱 끄기: 프레임이 크게 오르지만 화면이 다소 어둡고 단순해집니다.",
                }),
        new Option("vignette", "화면 모서리 비네팅", "on", true,
                new String[] {"on", "off"},
                new String[] {"켜기", "끄기"},
                new String[] {
                    "게임 기본 설정: 플레이 중 화면 모서리를 어둡게 처리.",
                    "모서리 어두워짐 효과를 제거합니다.",
                }),
        new Option("hide-minimap", "상단 미니맵 숨기기", "off", false,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기"},
                new String[] {
                    "게임 기본 설정: 상단 화면 우상단에 원형 미니맵을 표시합니다.",
                    "상단 우상단 원형 미니맵을 완전히 숨깁니다. 하단 듀오 지도와 전체 지도는 유지되며, FSR 3.1 끄기 시 깜빡임도 사라집니다.",
                }),
        new Option("shader-math", "셰이더 연산 정밀도", "exact", false,
                new String[] {"exact", "fast"},
                new String[] {"정확함", "고속 (Fast)"},
                new String[] {
                    "Xbox 360 규칙(0×무한=0)을 엄격하게 에뮬레이션합니다.",
                    "모바일 GPU 네이티브 곱셈 사용: 무거운 픽셀 셰이더 연산 약 40% 절감(재시작 필요).",
                }),
        new Option("eco-shading", "에코 셰이딩 (VRS)", "off", false,
                new String[] {"off", "2x1", "2x2"},
                new String[] {"끄기", "약함 (2×1)", "강함 (2×2)"},
                new String[] {
                    "모든 픽셀을 개별 셰이딩합니다.",
                    "3D 씬을 2×1 픽셀 단위로 셰이딩(HUD·텍스트·나뭇잎 선명 유지, 약 +8% FPS).",
                    "3D 씬을 2×2 픽셀 단위로 셰이딩(HUD·텍스트·나뭇잎 선명 유지, 약 +10% FPS).",
                }),
        new Option("anisotropic", "텍스처 필터링", "16", false,
                new String[] {"off", "4", "8", "16"},
                new String[] {"게임 기본값", "4x", "8x", "16x"},
                new String[] {
                    "게임 기본 필터링(원거리 바닥 텍스처가 흐려짐).",
                    "비등방성 필터링 4x.",
                    "비등방성 필터링 8x.",
                    "비등방성 필터링 16x: 원거리 지면이 선명하며 성능 손실이 거의 없습니다.",
                }),
        new Option("experimental", "실험적 기능", "closed", true,
                new String[] {"closed", "open"},
                new String[] {"접힘", "펼침"},
                new String[] {
                    "실험적 최적화 및 드라이버 설정(접혀 있음 — 선택해서 펼치기).",
                    "실험적 최적화 및 드라이버 설정(펼쳐짐 — 일부 옵션은 기기별 편차가 있을 수 있음).",
                }).asSection(),
        new Option("vulkan-driver", "Vulkan 드라이버", "system", false,
                new String[] {"system"},
                new String[] {"시스템 기본"},
                new String[] {VulkanDrivers.SYSTEM_DETAIL}).inGroup("experimental"),
        new Option("vulkan-driver-import", "드라이버 패키지 가져오기", "open", true,
                new String[] {"open"},
                new String[] {"선택…"},
                new String[] {VulkanDrivers.IMPORT_DETAIL}).asAction().inGroup("experimental"),
        new Option("vulkan-driver-remove", "선택한 드라이버 제거", "open", true,
                new String[] {"open"},
                new String[] {"제거"},
                new String[] {""}).asAction().inGroup("experimental"),
        new Option("float-controls", "셰이더 부동소수점 완화 (Duo)", "off", false,
                new String[] {"off", "fast"},
                new String[] {"정확함", "완화 (고속)"},
                new String[] {
                    "SPIR-V NaN/Inf/부호0 보존 및 반올림 모드를 유지합니다.",
                    "SPIR-V 부동소수점 제약 완화(DAO_HACK_NO_FLOAT_CONTROLS=nr)로 Adreno ALU 부하 절감(재시작 필요).",
                }).inGroup("experimental"),
        new Option("async-shaders", "비동기 셰이더 컴파일 (Duo)", "off", false,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기 (끊김 감소)"},
                new String[] {
                    "동기 컴파일(기본값).",
                    "본 화면은 백그라운드 비동기 컴파일로 끊김을 줄이고, 초상화·썸네일은 자동 동기 컴파일로 정상 표시합니다.",
                }).inGroup("experimental"),
        new Option("no-sample-mask", "Adreno Early-Z (SampleMask 제거)", "off", false,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기 (고속)"},
                new String[] {
                    "기본 gl_SampleMask 출력을 유지합니다.",
                    "픽셀 셰이더의 gl_SampleMask 출력을 제거해 Adreno Early-Z 하드웨어 컬링을 활성화합니다(재시작 필요).",
                }).inGroup("experimental"),
        new Option("implicit-lod", "2D 텍스처 암시적 LOD (Duo)", "off", false,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기 (고속)"},
                new String[] {
                    "Xbox 360 명시적 그래디언트 텍스처 샘플링을 사용합니다.",
                    "2D 텍스처에 모바일 GPU 고속 암시적 LOD 샘플링을 사용합니다(재시작 필요).",
                }).inGroup("experimental"),
        new Option("no-nmin", "네이티브 Min/Max 연산 (Duo)", "off", false,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기 (고속)"},
                new String[] {
                    "NaN을 보존하는 NMin/NMax/NClamp 연산을 에뮬레이션합니다.",
                    "GPU 네이티브 FMin/FMax/FClamp 명령을 사용해 셰이더 명령 수를 줄입니다(재시작 필요).",
                }).inGroup("experimental"),
        new Option("texture-no-snap", "텍스처 좌표 보정 생략 (Duo)", "off", false,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기 (고속)"},
                new String[] {
                    "Xbox 360처럼 텍스처를 읽을 때마다 좌표를 텍셀에 맞춥니다.",
                    "텍셀 좌표 보정을 생략합니다(Adreno 722에서 약 4~5ms 절감). 글자·UI 가장자리가 살짝 어긋날 수 있습니다(재시작 필요).",
                }).inGroup("experimental"),
        new Option("texture-no-int-scale", "텍스처 16비트 반올림 생략 (Duo)", "off", false,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기 (고속)"},
                new String[] {
                    "텍스처를 읽은 값을 Xbox 360처럼 16비트 정밀도로 반올림합니다.",
                    "읽은 값의 16비트 반올림을 생략합니다(텍스처를 읽을 때마다 연산 6개 절감). 색 띠가 아주 약간 달라질 수 있습니다(재시작 필요).",
                }).inGroup("experimental"),
        new Option("transfer-cutout", "오버라이트 전송 생략 (Cut-out)", "on", false,
                new String[] {"on", "off"},
                new String[] {"켜기 (권장)", "끄기"},
                new String[] {
                    "완전히 덮어쓰는 렌더 타겟의 불필요한 EDRAM 전송을 생략합니다(약 +6% FPS).",
                    "전송 생략을 끕니다(화면 오류 비교 테스트용, 재시작 필요).",
                }).inGroup("experimental"),
        new Option("shadow-rate", "그림자 갱신 주기 (Duo)", "1", true,
                new String[] {"1", "2", "3"},
                new String[] {"매 프레임 (기본)", "2프레임마다 (1/2)", "3프레임마다 (1/3)"},
                new String[] {
                    "매 프레임 동적 그림자 맵을 갱신합니다(기본값).",
                    "2프레임마다 그림자 맵을 갱신하고 직전 그림자를 재사용합니다(그림자 부하 -50%, 즉시 반영).",
                    "3프레임마다 그림자 맵을 갱신하고 직전 그림자를 재사용합니다(그림자 부하 -67%, 즉시 반영).",
                }).inGroup("experimental"),
        new Option("shadow-small-cull", "그림자 소형 오브젝트 생략 (Duo)", "off", true,
                new String[] {"off", "300", "600"},
                new String[] {"끄기 (기본)", "보통 (<300)", "강함 (<600)"},
                new String[] {
                    "모든 그림자 오브젝트를 그대로 그립니다(기본값).",
                    "그림자 패스에서 작은 잔디·소품(인덱스 <300)만 생략하고 캐릭터·건물 그림자는 유지합니다(즉시 반영).",
                    "그림자 패스에서 소형 오브젝트(인덱스 <600)를 생략해 GPU 부담을 더 줄입니다(즉시 반영).",
                }).inGroup("experimental"),
        new Option("glyphs", "버튼 아이콘 표시", "xbox", false,
                new String[] {"xbox", "nintendo", "playstation"},
                new String[] {"Xbox", "Nintendo", "PlayStation"},
                new String[] {
                    "하단 A, 우측 B (Xbox 배열).",
                    "하단 B, 우측 A (Nintendo 배열).",
                    "하단 ✕, 우측 ○ (PlayStation 배열).",
                }),
        new Option("skip_intro_logos", "인트로 로고", "show", false,
                new String[] {"show", "skip"},
                new String[] {"표시", "건너뛰기"},
                new String[] {
                    "시작 시 EA, BioWare, Edge of Reality 로고 영상을 재생합니다.",
                    "로고를 건너뛰고 바로 타이틀 화면으로 이동합니다.",
                }),
        new Option("autosave-on-pause", "백그라운드 전환 시 자동 저장", "off", true,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기"},
                new String[] {
                    "앱을 내리면 현재 상태만 일시 정지합니다(안드로이드가 앱을 종료하면 미저장 진행분 손실).",
                    "탐험 중 앱을 내릴 때 자동 저장(약 2.5초)을 먼저 수행한 뒤 일시 정지합니다.",
                }),
        new Option("adpf-boost", "CPU 성능 힌트 부스트 (ADPF)", "on", false,
                new String[] {"on", "off"},
                new String[] {"켜기 (권장)", "끄기"},
                new String[] {
                    "Android ADPF 세션으로 게임 핵심 스레드의 빅/프라임 코어 클럭을 적극 유지합니다.",
                    "ADPF CPU 부스트를 끕니다(발열/배터리 비교용, 재시작 필요).",
                }),
        new Option("heat", "발열 제어", "closed", true,
                new String[] {"closed", "open"},
                new String[] {"접힘", "펼침"},
                new String[] {
                    "기기 발열을 줄이는 옵션(접혀 있음 — 선택해서 펼치기).",
                    "기기 발열을 줄이는 세부 옵션(펼쳐짐).",
                }).asSection(),
        new Option("thermal-guard", "과열 시 프레임 자동 제한", "off", true,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기"},
                new String[] {
                    "기기 온도와 무관하게 설정한 프레임을 유지합니다.",
                    "GPU 75°C 또는 빅 코어 88°C 도달 시 프레임을 한 단계 낮추고, 식으면 복귀합니다.",
                }).inGroup("heat"),
        new Option("heat-cpu-rest", "대기 중 CPU 휴식", "on", true,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기"},
                new String[] {
                    "콘솔처럼 스핀 대기(코어 점유 및 발열 증가).",
                    "스레드 대기 시 코어를 쉬게 해 발열과 전력 소비를 크게 줄입니다.",
                }).inGroup("heat"),
        new Option("heat-gpu-wait", "GPU 대기 중 CPU 휴식", "on", true,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기"},
                new String[] {
                    "GPU 완료를 기다릴 때 CPU가 계속 회전합니다(발열 증가).",
                    "GPU가 그리는 동안 렌더 스레드를 대기시켜 프레임 손실 없이 발열을 줄입니다.",
                }).inGroup("heat"),
        new Option("headphones", "헤드폰 출력", "stereo", true,
                new String[] {"stereo", "surround"},
                new String[] {"스테레오", "서라운드"},
                new String[] {
                    "기본 스테레오 믹스다운.",
                    "헤드폰 착용 시 게임의 5채널 입체 음향을 배치합니다.",
                }),
        new Option("volume-boost", "볼륨 증폭", "off", true,
                new String[] {"off", "6", "12", "18"},
                new String[] {"끄기", "+6 dB", "+12 dB", "+18 dB"},
                new String[] {
                    "게임 원본 볼륨 그대로 출력합니다.",
                    "약간 크게(+6 dB, 피크 리미터 적용).",
                    "크게(+12 dB, 내장 스피커 추천).",
                    "가장 크게(+18 dB).",
                }),
        new Option("deck", "보조 화면 (하단 스크린)", "on", false,
                new String[] {"on", "off"},
                new String[] {"컴패니언 덱", "끄기"},
                new String[] {
                    "플레이 중 하단 화면에 파티·퀘스트·지도·아이템 컴패니언 덱을 표시합니다.",
                    "하단 화면을 사용하지 않습니다(듀얼스크린 합성 부하 완전 제거).",
                }),
        new Option("perf", "성능 탭/오버레이", "off", true,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기"},
                new String[] {
                    "성능 수치를 숨깁니다.",
                    "FPS, 프레임 시간, 하위 1%, 소비 전력, 해상도를 하단 성능 탭(또는 상단 오버레이)에 표시합니다.",
                }),
        new Option(DebugReport.OPTION, "디버깅 모드", "off", false,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기"},
                new String[] {
                    "일반 실행(추가 로그 파일 저장 안 함).",
                    "다음 실행부터 전체 로그와 세이브를 기록하고 버그 리포트 내보내기를 활성화합니다.",
                }),
        new Option("touch-controls", "온스크린 컨트롤러", "off", true,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기"},
                new String[] {
                    "물리 컨트롤러만 사용합니다.",
                    "화면에 터치용 Xbox 가상 패드를 표시합니다.",
                }),
        new Option("touch-scale", "온스크린 컨트롤러 크기", "100", true,
                new String[] {"50", "60", "70", "80", "90", "100", "115", "130", "150"},
                new String[] {"50%", "60%", "70%", "80%", "90%", "100%", "115%", "130%",
                    "150%"},
                new String[] {
                    "기본 크기의 50%.",
                    "기본 크기의 60%.",
                    "기본 크기의 70%.",
                    "기본 크기의 80%.",
                    "기본 크기의 90%.",
                    "기본 크기(100%).",
                    "기본 크기의 115%.",
                    "기본 크기의 130%.",
                    "기본 크기의 150%.",
                }),
        new Option("touch-layout-adjust", "온스크린 컨트롤러 배치 조정", "open", true,
                new String[] {"open"},
                new String[] {"조정"},
                new String[] {
                    "가상 패드 버튼 위치를 드래그해 원하는 곳에 배치합니다.",
                }).asAction(),
        new Option("language", "게임 언어", "en", false,
                new String[] {"en", "es", "it"},
                new String[] {"English", "Español", "Italiano"},
                new String[] {
                    "게임 기본 텍스트: 영어 (한글 패치 모드 사용 시 English 유지 권장).",
                    "스페인어 텍스트 (음성은 영어).",
                    "이탈리아어 텍스트 (음성은 영어).",
                }),
        new Option("cheat-immortal", "치트: 파티 무적", "off", true,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기"},
                new String[] {
                    "정상적으로 피해를 입습니다.",
                    "파티원이 사망하지 않습니다(세이브 로드 후 다시 적용 필요).",
                }),
        new Option("cheat-skills", "치트: 설득/스킬 체크 자동 성공", "off", true,
                new String[] {"off", "on"},
                new String[] {"끄기", "켜기"},
                new String[] {
                    "설득·위협 등을 정상 판정합니다.",
                    "대화 중 모든 스킬 체크가 자동 성공합니다.",
                }),
        new Option("cheat-kill", "치트: 주변 적 모두 처치", "now", true,
                new String[] {"now"},
                new String[] {"실행"},
                new String[] {
                    "현재 구역의 적대적 적을 모두 처치합니다(확인 버튼 또는 탭으로 실행).",
                }),
        new Option("cheat-gold", "치트: 골드 추가", "100", true,
                new String[] {"1", "10", "100", "1000"},
                new String[] {"+1 골드", "+10 골드", "+100 골드", "+1,000 골드"},
                new String[] {
                    "수량을 고른 뒤 확인 버튼이나 항목 이름을 탭하면 지급됩니다.",
                    "수량을 고른 뒤 확인 버튼이나 항목 이름을 탭하면 지급됩니다.",
                    "수량을 고른 뒤 확인 버튼이나 항목 이름을 탭하면 지급됩니다.",
                    "수량을 고른 뒤 확인 버튼이나 항목 이름을 탭하면 지급됩니다.",
                }),
        new Option("cheat-xp", "치트: 경험치 추가", "5000", true,
                new String[] {"1000", "5000", "20000", "100000"},
                new String[] {"+1,000 XP", "+5,000 XP", "+20,000 XP", "+100,000 XP"},
                new String[] {
                    "수량을 고른 뒤 확인 버튼이나 항목 이름을 탭하면 지급됩니다.",
                    "수량을 고른 뒤 확인 버튼이나 항목 이름을 탭하면 지급됩니다.",
                    "수량을 고른 뒤 확인 버튼이나 항목 이름을 탭하면 지급됩니다.",
                    "수량을 고른 뒤 확인 버튼이나 항목 이름을 탭하면 지급됩니다.",
                }),
    };

    /** PLAN 10.14: a cheat that is done on demand, not a setting (OptionsPanel). */
    /**
     * PLAN 10.21 (the owner, 2026-11-08): the panel's tabs. Launcher (the files, Build, the
     * mods, Launch - before the game only), Visual, Audio, Performance, Game.
     */
    static final int TAB_LAUNCHER = 0;
    static final int TAB_VISUAL = 1;
    static final int TAB_AUDIO = 2;
    static final int TAB_PERFORMANCE = 3;
    static final int TAB_GAME = 4;
    static final String[] TAB_NAMES = {"런처", "그래픽", "오디오", "성능", "게임"};

    /** The tab an option is on: the picture's, the sound's, the heat's, else the game's. */
    static int tabOf(Option option) {
        switch (option.file) {
            case "headphones":
            case "volume-boost":
                return TAB_AUDIO;
            case "adpf-boost":
            case "heat":
            case "thermal-guard":
            case "heat-cpu-rest":
            case "heat-gpu-wait":
            case "perf":
                return TAB_PERFORMANCE;
            case "frame-rate":
            case "upscaling":
            case "aspect":
            case "resolution":
            case "fov":
            case "fov-conversation":
            case "fsr3":
            case "motion-blur":
            case "dof":
            case "fsr3-sharpen":
            case "frame-generation":
            case "colour":
            case "hdr":
            case "hdr-white":
            case "shadows":
            case "post-processing":
            case "vignette":
            case "hide-minimap":
            case "shader-math":
            case "eco-shading":
            case "anisotropic":
            case "experimental":
            case "vulkan-driver":
            case "vulkan-driver-import":
            case "vulkan-driver-remove":
            case "float-controls":
            case "async-shaders":
            case "no-sample-mask":
            case "implicit-lod":
            case "no-nmin":
            case "texture-no-snap":
            case "texture-no-int-scale":
            case "transfer-cutout":
            case "shadow-rate":
            case "shadow-small-cull":
                return TAB_VISUAL;
            default:
                return TAB_GAME;
        }
    }

    static boolean isCheatAction(String file) {
        return file.equals("cheat-kill") || file.equals("cheat-gold") || file.equals("cheat-xp");
    }

    /** PLAN 9.17: the field of view rows' words, one per value. */
    private static String[] fovDetails(String where) {
        String[] details = new String[9];
        for (int i = 0; i < details.length; i++) {
            details[i] = where + (i == 2 ? " 게임 기본 시야각."
                    : i < 2 ? " 기본보다 좁음(더 가까이 보임)." : " 기본보다 넓음(주변이 더 넓게 보임).");
        }
        return details;
    }

    /** PLAN 8: the handheld has a second display for the deck (GameActivity, Deck). */
    static boolean deckAvailable;

    /** PLAN 9.2: the display takes HDR10 (GameActivity, from Display.HdrCapabilities). */
    static boolean hdrAvailable;

    private Options() {
    }

    /** The options this device offers: HDR's only where the display takes HDR10. */
    static Option[] available() {
        java.util.ArrayList<Option> offered = new java.util.ArrayList<>();
        for (Option option : ALL) {
            if (option.file.startsWith("hdr") && !hdrAvailable) {
                continue;
            }
            if (option.file.equals("deck") && !deckAvailable) {
                continue;
            }
            offered.add(option);
        }
        return offered.toArray(new Option[0]);
    }

    /** The option written to {@code file}. */
    static Option byFile(String file) {
        for (Option option : ALL) {
            if (option.file.equals(file)) {
                return option;
            }
        }
        throw new IllegalArgumentException(file);
    }

    /** The option's file, or its default when there is none or it says something else. */
    /** PLAN 9.22: Rendering resolution's sizes, by aspect. */
    private static final java.util.Set<String> FOUR_BY_THREE = new java.util.HashSet<>(
            java.util.Arrays.asList("640x480", "960x720", "1280x960", "1440x1080"));

    /** PLAN 9.22: whether the value is offered - Rendering resolution only its aspect's sizes. */
    static boolean allowed(File dir, Option option, String value) {
        if (!option.file.equals("resolution")) {
            return true;
        }
        return FOUR_BY_THREE.contains(value) == "4:3".equals(read(dir, byFile("aspect")));
    }

    /** PLAN 9.22: Rendering resolution's default for the aspect chosen. */
    static String resolutionDefault(File dir) {
        return "4:3".equals(read(dir, byFile("aspect"))) ? "960x720" : "1280x720";
    }

    static String read(File dir, Option option) {
        if (option.file.equals("resolution")) {
            String value = readKnown(dir, option);
            return value != null && allowed(dir, option, value) ? value : resolutionDefault(dir);
        }
        String value = readKnown(dir, option);
        return value != null ? value : option.defaultValue;
    }

    /** The file's value if it is one of the option's, else null. */
    private static String readKnown(File dir, Option option) {
        File file = new File(dir, option.file);
        try (BufferedReader in = new BufferedReader(new FileReader(file))) {
            String line = in.readLine();
            String value = line == null ? "" : line.trim().toLowerCase(Locale.ROOT);
            for (String known : option.values) {
                if (known.equals(value)) {
                    return value;
                }
            }
        } catch (IOException e) {
            // None yet: the default.
        }
        return null;
    }

    static boolean write(File dir, Option option, String value) {
        File file = new File(dir, option.file);
        try (FileWriter out = new FileWriter(file)) {
            out.write(value + "\n");
            Log.i(TAG, "options: " + option.file + " = " + value);
            return true;
        } catch (IOException e) {
            Log.e(TAG, "options: cannot write " + file, e);
            return false;
        }
    }
}
