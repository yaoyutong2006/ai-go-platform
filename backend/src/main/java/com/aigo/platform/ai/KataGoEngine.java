package com.aigo.platform.ai;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Function;

/**
 * 常驻 KataGo GTP 进程管理器。
 * <p>
 * - 进程首次使用时惰性启动，之后所有请求串行复用同一个进程（ReentrantLock 公平锁）；
 * - 每次启动都会在工作目录重新生成 gtp.cfg（中国规则、贴目由 GTP 指令设置、分析结果统一按
 *   当前行棋方视角输出 reportAnalysisWinratesAs = SIDETOMOVE）；
 * - 请求超时或进程意外退出时会强制结束进程，下一次请求自动重新拉起。
 */
@Component
public class KataGoEngine {

    private static final Logger log = LoggerFactory.getLogger(KataGoEngine.class);
    private static final int STDERR_TAIL_LIMIT = 12;
    private static final java.util.regex.Pattern VERSION_PATTERN =
            java.util.regex.Pattern.compile("(KataGo\\s+v[0-9A-Za-z._-]+)");

    private final KataGoProperties props;
    private final ReentrantLock lock = new ReentrantLock(true);
    private final LinkedBlockingQueue<GtpResponse> responses = new LinkedBlockingQueue<>();
    private final Deque<String> stderrTail = new ArrayDeque<>();
    private final AtomicLong generation = new AtomicLong();
    private final GtpSession session = new GtpSession();

    private volatile Process process;
    private volatile BufferedWriter stdin;
    private volatile String version;
    private volatile String lastError;
    /** 仅表示“非运行态”的阶段：IDLE（从未启动）/ STARTING / DOWN */
    private volatile String phase = "IDLE";

    public KataGoEngine(KataGoProperties props) {
        this.props = props;
    }

    // ------------------------------------------------------------------ 对外 API

    public boolean isEnabled() {
        return props.isEnabled();
    }

    public boolean isConfigured() {
        return Files.isRegularFile(executablePath()) && Files.isRegularFile(modelPath());
    }

    public boolean isRunning() {
        Process p = process;
        return p != null && p.isAlive();
    }

    public String getState() {
        if (!props.isEnabled()) {
            return "DISABLED";
        }
        if (!isConfigured()) {
            return "MISCONFIGURED";
        }
        if (isRunning()) {
            return "RUNNING";
        }
        return phase;
    }

    public String getVersion() {
        return version;
    }

    public String getLastError() {
        return lastError;
    }

    public String getModelName() {
        Path model = modelPath();
        return model.getFileName() == null ? model.toString() : model.getFileName().toString();
    }

    public String getExecutable() {
        return executablePath().toString();
    }

    /**
     * 在独占会话中执行一段 GTP 交互。会话期间引擎进程被当前线程独占。
     */
    public <T> T withSession(Function<GtpSession, T> action) {
        lock.lock();
        try {
            if (process == null || !process.isAlive()) {
                startProcess();
            }
            return action.apply(session);
        } catch (KataGoException e) {
            lastError = e.getMessage();
            throw e;
        } finally {
            lock.unlock();
        }
    }

    @PreDestroy
    public void shutdown() {
        lock.lock();
        try {
            Process p = process;
            BufferedWriter w = stdin;
            if (p != null && p.isAlive()) {
                try {
                    if (w != null) {
                        w.write("quit\n");
                        w.flush();
                    }
                } catch (IOException ignored) {
                }
                try {
                    if (!p.waitFor(1500, TimeUnit.MILLISECONDS)) {
                        p.destroyForcibly();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    p.destroyForcibly();
                }
            }
            process = null;
            stdin = null;
            phase = "DOWN";
        } finally {
            lock.unlock();
        }
    }

    // ------------------------------------------------------------------ 会话

    public final class GtpSession {

        private GtpSession() {
        }

        /** 发送指令并返回合并后的响应体（使用默认指令超时 commandTimeoutMs）。 */
        public String command(String cmd) {
            return String.join("\n", lines(cmd, props.getCommandTimeoutMs()));
        }

        /** 发送指令并返回响应体的所有行。失败（? 开头）时抛出 KataGoException。 */
        public List<String> lines(String cmd, long timeoutMs) {
            GtpResponse r = send(cmd, timeoutMs);
            if (!r.success()) {
                String detail = r.lines().isEmpty() ? "未知错误" : String.join(" ", r.lines());
                throw new KataGoException("KataGo 指令失败（" + abbreviate(cmd) + "）：" + detail);
            }
            return r.lines();
        }
    }

    // ------------------------------------------------------------------ 进程管理

    private Path executablePath() {
        return Path.of(unquote(props.getExecutable()));
    }

    private Path modelPath() {
        return Path.of(unquote(props.getModel()));
    }

    private static String unquote(String s) {
        if (s == null) {
            return "";
        }
        String t = s.trim();
        if (t.length() >= 2 && t.startsWith("\"") && t.endsWith("\"")) {
            t = t.substring(1, t.length() - 1);
        }
        return t;
    }

    private String buildConfig() {
        int threads = Math.max(1, props.getNumSearchThreads());
        int cachePow = Math.max(10, Math.min(26, props.getNnCacheSizePowerOfTwo()));
        int initialVisits = Math.max(1, props.getAnalysis().getMaxVisits());
        return String.join("\n",
                "# Generated by AI Go Platform on engine start. Edits will be overwritten.",
                "logDir = logs",
                "logAllGTPCommunication = false",
                "logSearchInfo = false",
                "logToStderr = false",
                "rules = chinese",
                "maxVisits = " + initialVisits,
                "numSearchThreads = " + threads,
                "ponderingEnabled = false",
                "nnCacheSizePowerOfTwo = " + cachePow,
                "nnMutexPoolSizePowerOfTwo = 16",
                "allowResignation = false",
                "reportAnalysisWinratesAs = SIDETOMOVE",
                ""
        );
    }

    /** 以下方法必须在持有 lock 时调用。 */
    private void startProcess() {
        if (!props.isEnabled()) {
            throw new KataGoException("KataGo 引擎已禁用（app.katago.enabled=false）");
        }
        Path exe = executablePath();
        Path model = modelPath();
        if (!Files.isRegularFile(exe)) {
            phase = "DOWN";
            lastError = "未找到 KataGo 可执行文件：" + exe;
            throw new KataGoException(lastError);
        }
        if (!Files.isRegularFile(model)) {
            phase = "DOWN";
            lastError = "未找到 KataGo 模型文件：" + model;
            throw new KataGoException(lastError);
        }

        phase = "STARTING";
        Process p = null;
        try {
            Path workDir = Path.of(props.resolveWorkDir());
            Files.createDirectories(workDir);
            Files.createDirectories(workDir.resolve("logs"));
            Path cfg = workDir.resolve("gtp.cfg");
            Files.writeString(cfg, buildConfig(), StandardCharsets.UTF_8);

            ProcessBuilder pb = new ProcessBuilder(
                    exe.toString(), "gtp",
                    "-model", model.toString(),
                    "-config", cfg.toString());
            pb.directory(workDir.toFile());
            pb.redirectErrorStream(false);

            synchronized (stderrTail) {
                stderrTail.clear();
            }
            version = null;
            long gen = generation.incrementAndGet();

            long started = System.nanoTime();
            Process spawned = pb.start();
            p = spawned;
            this.process = spawned;
            this.stdin = new BufferedWriter(new OutputStreamWriter(spawned.getOutputStream(), StandardCharsets.UTF_8));

            Thread reader = new Thread(() -> readLoop(spawned, gen, spawned.getInputStream()), "katago-stdout");
            reader.setDaemon(true);
            reader.start();
            Thread err = new Thread(() -> drainStderr(spawned, gen), "katago-stderr");
            err.setDaemon(true);
            err.start();

            long timeout = Math.max(5000L, props.getStartupTimeoutMs());
            GtpResponse r = send("name", timeout);
            if (!r.success()) {
                throw new KataGoException("KataGo 握手失败：" + String.join(" ", r.lines()));
            }
            if (!r.lines().isEmpty() && !r.lines().get(0).isBlank()) {
                String name = r.lines().get(0).trim();
                if (version == null || !version.contains(" v")) {
                    version = name;
                }
            }
            phase = "RUNNING";
            lastError = null;
            long ms = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            log.info("KataGo 引擎已启动：{}（模型：{}，搜索线程：{}，耗时 {} ms）",
                    version, model.getFileName(), props.getNumSearchThreads(), ms);
        } catch (IOException e) {
            killProcess();
            lastError = "启动 KataGo 失败：" + e.getMessage();
            throw new KataGoException(lastError);
        } catch (RuntimeException e) {
            killProcess();
            if (e instanceof KataGoException ke) {
                lastError = ke.getMessage();
                throw ke;
            }
            lastError = "启动 KataGo 失败：" + e.getMessage();
            throw new KataGoException(lastError);
        }
    }

    private GtpResponse send(String command, long timeoutMs) {
        Process p = this.process;
        BufferedWriter w = this.stdin;
        long gen = generation.get();
        if (p == null || w == null || !p.isAlive()) {
            throw new KataGoException("KataGo 引擎未运行");
        }
        try {
            w.write(command);
            w.write("\n");
            w.flush();
        } catch (IOException e) {
            killProcess();
            lastError = "无法向 KataGo 发送指令：" + e.getMessage();
            throw new KataGoException(lastError);
        }

        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(200L, timeoutMs));
        while (true) {
            long remaining = deadline - System.nanoTime();
            try {
                GtpResponse r = remaining > 0
                        ? responses.poll(remaining, TimeUnit.NANOSECONDS)
                        : responses.poll();
                if (r == null) {
                    killProcess();
                    String msg = "AI 引擎响应超时（" + abbreviate(command) + "）";
                    lastError = msg;
                    throw new KataGoException(msg);
                }
                if (r.generation() != gen) {
                    continue;
                }
                if (r.eof()) {
                    String tail = stderrTailSnapshot();
                    killProcess();
                    String msg = "KataGo 进程已退出" + (tail.isEmpty() ? "" : "：" + tail);
                    lastError = msg;
                    throw new KataGoException(msg);
                }
                return r;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new KataGoException("等待 KataGo 响应被中断");
            }
        }
    }

    private void killProcess() {
        Process p = this.process;
        BufferedWriter w = this.stdin;
        this.process = null;
        this.stdin = null;
        if (p != null) {
            try {
                if (w != null && p.isAlive()) {
                    w.write("quit\n");
                    w.flush();
                }
            } catch (IOException ignored) {
            }
            try {
                if (p.isAlive() && !p.waitFor(400, TimeUnit.MILLISECONDS)) {
                    p.destroyForcibly();
                    p.waitFor(1000, TimeUnit.MILLISECONDS);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                p.destroyForcibly();
            }
        }
        if (w != null) {
            try {
                w.close();
            } catch (IOException ignored) {
            }
        }
        phase = "DOWN";
    }

    private void readLoop(Process p, long gen, InputStream in) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            List<String> body = null;
            boolean ok = false;
            String line;
            while ((line = reader.readLine()) != null) {
                if (body == null) {
                    if (!line.isEmpty() && (line.charAt(0) == '=' || line.charAt(0) == '?')) {
                        ok = line.charAt(0) == '=';
                        String rest = line.substring(1).trim();
                        body = new ArrayList<>();
                        if (!rest.isEmpty()) {
                            body.add(rest);
                        }
                    }
                    continue;
                }
                if (line.isEmpty()) {
                    responses.offer(new GtpResponse(ok, List.copyOf(body), gen, false));
                    body = null;
                } else {
                    body.add(line);
                }
            }
            if (body != null) {
                responses.offer(new GtpResponse(ok, List.copyOf(body), gen, false));
            }
        } catch (IOException ignored) {
        } finally {
            responses.offer(new GtpResponse(false, List.of(), gen, true));
            if (process == p) {
                phase = "DOWN";
                if (lastError == null) {
                    lastError = "KataGo 进程已退出";
                }
                log.warn("KataGo 进程已退出（exit={}）", safeExitValue(p));
            }
        }
    }

    private void drainStderr(Process p, long gen) {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(p.getErrorStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isBlank()) {
                    continue;
                }
                synchronized (stderrTail) {
                    stderrTail.addLast(line);
                    while (stderrTail.size() > STDERR_TAIL_LIMIT) {
                        stderrTail.removeFirst();
                    }
                }
                if (version == null || !version.contains(" v")) {
                    java.util.regex.Matcher m = VERSION_PATTERN.matcher(line);
                    if (m.find()) {
                        version = m.group(1);
                    }
                }
                String upper = line.toUpperCase(Locale.ROOT);
                if (upper.contains("FATAL") || upper.contains("UNCAUGHT") || line.contains("Exception")) {
                    if (gen == generation.get()) {
                        lastError = line;
                    }
                    log.warn("KataGo: {}", line);
                } else if (upper.contains("ERROR")) {
                    log.warn("KataGo: {}", line);
                } else {
                    log.debug("KataGo: {}", line);
                }
            }
        } catch (IOException ignored) {
        }
    }

    private String stderrTailSnapshot() {
        synchronized (stderrTail) {
            if (stderrTail.isEmpty()) {
                return "";
            }
            return String.join(" | ", stderrTail);
        }
    }

    private static int safeExitValue(Process p) {
        try {
            return p.exitValue();
        } catch (IllegalThreadStateException e) {
            return -1;
        }
    }

    private static String abbreviate(String s) {
        if (s == null) {
            return "";
        }
        String single = s.replace('\n', ' ');
        return single.length() <= 60 ? single : single.substring(0, 60) + "…";
    }

    private record GtpResponse(boolean success, List<String> lines, long generation, boolean eof) {
    }
}
