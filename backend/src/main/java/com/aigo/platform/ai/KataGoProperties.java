package com.aigo.platform.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * KataGo 引擎相关配置（application.yml 中的 app.katago）。
 */
@Component
@ConfigurationProperties(prefix = "app.katago")
public class KataGoProperties {

    /** 是否启用 KataGo */
    private boolean enabled = true;

    /** katago 可执行文件路径 */
    private String executable = "D:/ai-go-platform/katago/katago.exe";

    /** 模型文件路径（.bin.gz / .txt.gz 或解压后的 .bin 均可）；默认轻量 b15c192 模型，CPU 上 19 路一手约 0.3~1 秒 */
    private String model = "D:/ai-go-platform/katago/nets/kata1-b15c192-s1672170752-d466197061.txt.gz";

    /** 运行目录（生成 gtp.cfg 与 logs）；为空时使用系统临时目录下的 aigo-katago */
    private String workDir = "";

    private int numSearchThreads = 6;

    private int nnCacheSizePowerOfTwo = 18;

    /** 单次搜索命令的最大等待时间（毫秒） */
    private long requestTimeoutMs = 180_000;

    /** 启动加载模型的最大等待时间（毫秒） */
    private long startupTimeoutMs = 150_000;

    /** 普通 GTP 指令（同步棋谱等）的等待时间（毫秒） */
    private long commandTimeoutMs = 30_000;

    /** 分析结果中最多返回的候选点数量 */
    private int maxCandidates = 5;

    /** 应用启动后是否后台预热引擎（提前加载模型） */
    private boolean warmupOnStartup = true;

    /** 主动请求「分析当前局面」时的搜索预算 */
    private Limit analysis = new Limit(24, 12.0);

    /** 终局判断死子 / 形势时的搜索预算 */
    private Limit scoring = new Limit(16, 10.0);

    /** 各难度对应的搜索预算 */
    private Map<String, Limit> difficulties = new LinkedHashMap<>();

    public KataGoProperties() {
        difficulties.put("easy", new Limit(8, 5.0));
        difficulties.put("medium", new Limit(24, 12.0));
        difficulties.put("hard", new Limit(64, 40.0));
    }

    public Limit limitFor(String difficulty) {
        String key = difficulty == null ? "medium" : difficulty.trim().toLowerCase(Locale.ROOT);
        Limit limit = difficulties.get(key);
        if (limit == null) {
            limit = difficulties.get("medium");
        }
        if (limit == null) {
            limit = new Limit(24, 12.0);
        }
        return limit;
    }

    public String resolveWorkDir() {
        if (workDir != null && !workDir.isBlank()) {
            return workDir;
        }
        return Path.of(System.getProperty("java.io.tmpdir"), "aigo-katago").toString();
    }

    public static class Limit {
        private int maxVisits;
        private double maxTimeSeconds;

        public Limit() {
        }

        public Limit(int maxVisits, double maxTimeSeconds) {
            this.maxVisits = maxVisits;
            this.maxTimeSeconds = maxTimeSeconds;
        }

        public int getMaxVisits() {
            return maxVisits;
        }

        public void setMaxVisits(int maxVisits) {
            this.maxVisits = maxVisits;
        }

        public double getMaxTimeSeconds() {
            return maxTimeSeconds;
        }

        public void setMaxTimeSeconds(double maxTimeSeconds) {
            this.maxTimeSeconds = maxTimeSeconds;
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getExecutable() {
        return executable;
    }

    public void setExecutable(String executable) {
        this.executable = executable;
    }

    public String getModel() {
        return model;
    }

    public void setModel(String model) {
        this.model = model;
    }

    public String getWorkDir() {
        return workDir;
    }

    public void setWorkDir(String workDir) {
        this.workDir = workDir;
    }

    public int getNumSearchThreads() {
        return numSearchThreads;
    }

    public void setNumSearchThreads(int numSearchThreads) {
        this.numSearchThreads = numSearchThreads;
    }

    public int getNnCacheSizePowerOfTwo() {
        return nnCacheSizePowerOfTwo;
    }

    public void setNnCacheSizePowerOfTwo(int nnCacheSizePowerOfTwo) {
        this.nnCacheSizePowerOfTwo = nnCacheSizePowerOfTwo;
    }

    public long getRequestTimeoutMs() {
        return requestTimeoutMs;
    }

    public void setRequestTimeoutMs(long requestTimeoutMs) {
        this.requestTimeoutMs = requestTimeoutMs;
    }

    public long getStartupTimeoutMs() {
        return startupTimeoutMs;
    }

    public void setStartupTimeoutMs(long startupTimeoutMs) {
        this.startupTimeoutMs = startupTimeoutMs;
    }

    public long getCommandTimeoutMs() {
        return commandTimeoutMs;
    }

    public void setCommandTimeoutMs(long commandTimeoutMs) {
        this.commandTimeoutMs = commandTimeoutMs;
    }

    public int getMaxCandidates() {
        return maxCandidates;
    }

    public void setMaxCandidates(int maxCandidates) {
        this.maxCandidates = maxCandidates;
    }

    public boolean isWarmupOnStartup() {
        return warmupOnStartup;
    }

    public void setWarmupOnStartup(boolean warmupOnStartup) {
        this.warmupOnStartup = warmupOnStartup;
    }

    public Limit getAnalysis() {
        return analysis;
    }

    public void setAnalysis(Limit analysis) {
        this.analysis = analysis;
    }

    public Limit getScoring() {
        return scoring;
    }

    public void setScoring(Limit scoring) {
        this.scoring = scoring;
    }

    public Map<String, Limit> getDifficulties() {
        return difficulties;
    }

    public void setDifficulties(Map<String, Limit> difficulties) {
        this.difficulties = difficulties;
    }
}
