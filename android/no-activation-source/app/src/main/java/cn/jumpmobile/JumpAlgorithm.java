package cn.jumpmobile;

/** Runtime-selectable jump algorithms exposed by the all-in-one build. */
final class JumpAlgorithm {
    static final String STABLE_MASTER = "stable_master";
    static final String BURNINGCL_FLOOD = "burningcl_flood";
    static final String WINDOWS_EXE = "windows_exe";
    static final String ENHANCED_CENTER = "enhanced_center";
    static final String COMMUNITY_CLASSIC = "classic_135";
    static final String COMMUNITY_SLIM = "slim_1700";

    static final String[] IDS = {
            STABLE_MASTER,
            BURNINGCL_FLOOD,
            WINDOWS_EXE,
            ENHANCED_CENTER,
            COMMUNITY_CLASSIC,
            COMMUNITY_SLIM
    };

    static final String[] LABELS = {
            "经典稳定主分支（推荐）",
            "边界洪泛高分版（burningcl）",
            "Windows 原程序核心",
            "增强轮廓中心算法",
            "开源经典线性算法",
            "开源 Slim 水平算法"
    };

    private JumpAlgorithm() {}

    static String normalize(String value) {
        if (value != null) {
            for (String id : IDS) {
                if (id.equals(value)) {
                    return id;
                }
            }
            if (value.startsWith("stable") || value.startsWith("upstream")) {
                return STABLE_MASTER;
            }
            if (value.startsWith("windows")) {
                return WINDOWS_EXE;
            }
            if (value.startsWith("classic")) {
                return COMMUNITY_CLASSIC;
            }
            if (value.startsWith("slim")) {
                return COMMUNITY_SLIM;
            }
            if (value.startsWith("custom") || value.contains("diagnostic")
                    || value.startsWith("modified") || value.startsWith("ai")) {
                return ENHANCED_CENTER;
            }
        }
        return defaultForBuild();
    }

    static String defaultForBuild() {
        String buildMode = BuildConfig.ALGORITHM_MODE;
        if (buildMode == null || buildMode.startsWith("multi")
                || buildMode.startsWith("stable") || buildMode.startsWith("upstream")) {
            return STABLE_MASTER;
        }
        if (buildMode.startsWith("windows")) {
            return WINDOWS_EXE;
        }
        if (buildMode.startsWith("classic")) {
            return COMMUNITY_CLASSIC;
        }
        if (buildMode.startsWith("slim")) {
            return COMMUNITY_SLIM;
        }
        return ENHANCED_CENTER;
    }

    static int indexOf(String id) {
        String normalized = normalize(id);
        for (int i = 0; i < IDS.length; i++) {
            if (IDS[i].equals(normalized)) {
                return i;
            }
        }
        return 0;
    }

    static String idAt(int index) {
        return IDS[Math.max(0, Math.min(index, IDS.length - 1))];
    }

    static String description(String id) {
        switch (normalize(id)) {
            case WINDOWS_EXE:
                return "按你提供的 Windows 程序还原：原版窄色域识别、欧氏距离 × k + b，并用固定点真实 shell 按压。";
            case BURNINGCL_FLOOD:
                return "burningcl/wechat_jump_hack：棋子包围盒、目标颜色洪泛边界、白色中心点优先，固定 1.390 分辨率系数。";
            case ENHANCED_CENTER:
                return "手机端增强版：多行轮廓追踪、双帧确认、水平等距距离和线性按压，可排除平台阴影及侧面。";
            case COMMUNITY_CLASSIC:
                return "开源早期经典版：原版落点识别、分辨率归一化欧氏距离 × k + b。";
            case COMMUNITY_SLIM:
                return "开源 auto_slim：增强识别后只使用水平距离，按 1700 × 水平像素 / 截图宽度计算。";
            case STABLE_MASTER:
            default:
                return "wangshub/wechat_jump_game 经典稳定主分支：原版识别、非线性运动公式和随机短滑动手势。";
        }
    }

    static double defaultCoefficient(String id, int screenWidth) {
        String normalized = normalize(id);
        if (STABLE_MASTER.equals(normalized)) {
            return 1.392;
        }
        int safeWidth = Math.max(1, screenWidth);
        return 1.35 * 1080.0 / safeWidth;
    }

    static boolean isStable(String id) {
        return STABLE_MASTER.equals(normalize(id));
    }

    static boolean isWindows(String id) {
        return WINDOWS_EXE.equals(normalize(id));
    }

    static boolean isFlood(String id) {
        return BURNINGCL_FLOOD.equals(normalize(id));
    }

    static boolean isEnhanced(String id) {
        return ENHANCED_CENTER.equals(normalize(id));
    }

    static boolean isClassic(String id) {
        return COMMUNITY_CLASSIC.equals(normalize(id));
    }

    static boolean isSlim(String id) {
        return COMMUNITY_SLIM.equals(normalize(id));
    }
}
