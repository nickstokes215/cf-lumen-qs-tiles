package eu.chainfire.lumen.qs;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Тонкая оболочка над su (Magisk / KernelSU / аналоги).
 * Сторонних библиотек нет специально: проект собирается в AIDE на телефоне.
 *
 * root самому приложению нужен не для факта «плитка существует», а для:
 *  - чтения чужих shared_prefs (ночь, день, автомат), не на каждое нажатие;
 *  - тихой выдачи доступа к уведомлениям (settings put secure), один раз;
 *  - am broadcast / am start, если обычный Intent из фона не дошёл.
 * Нажатие плитки «CF.lumen» root не зовёт: dumpsys notification вешает шторку.
 * Если приёмник Tasker экспортирован, переключение фильтром возможно и без root.
 */
public final class RootShell {

    private RootShell() {
    }

    public static final class Result {
        public final int code;
        public final String out;
        public final boolean ok;

        Result(int code, String out, boolean ok) {
            this.code = code;
            this.out = out == null ? "" : out;
            this.ok = ok;
        }
    }

    /** true, только если su реально даёт uid=0, а не просто существует файл. */
    public static boolean available() {
        Result r = run("id", 5000L);
        return r.ok && r.out.contains("uid=0");
    }

    private static volatile String suBin;

    private static final String[] SU_CANDIDATES = new String[] {
            "su",
            "/system/bin/su",
            "/system/xbin/su",
            "/debug_ramdisk/su",
            "/data/adb/ksu/bin/su",
            "/data/adb/magisk/su"
    };

    public static Result run(String command, long timeoutMs) {
        String cached = suBin;
        if (cached != null) {
            Result hit = runWith(cached, command, timeoutMs);
            if (hit != null) {
                return hit;
            }
            suBin = null;
        }
        for (int i = 0; i < SU_CANDIDATES.length; i++) {
            Result attempt = runWith(SU_CANDIDATES[i], command, timeoutMs);
            if (attempt != null) {
                suBin = SU_CANDIDATES[i];
                return attempt;
            }
        }
        return new Result(-1, "su не найден", false);
    }

    /** null — бинарник не запустился. Иначе результат, даже если код выхода не ноль. */
    private static Result runWith(String bin, String command, long timeoutMs) {
        Process process = null;
        try {
            // Команда уходит в stdin su, а не в sh -c одной строкой:
            // так не ломаются кавычки внутри am broadcast.
            process = new ProcessBuilder(bin)
                    .redirectErrorStream(true)
                    .start();
            OutputStream os = process.getOutputStream();
            os.write(command.getBytes(StandardCharsets.UTF_8));
            os.write('\n');
            os.write("exit\n".getBytes(StandardCharsets.UTF_8));
            os.flush();
            os.close();

            final Process waiting = process;
            final int[] exit = new int[] {-1};
            Thread waiter = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        exit[0] = waiting.waitFor();
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                    }
                }
            }, "lumen-su-wait");
            waiter.start();
            waiter.join(timeoutMs);
            String out = readFully(process.getInputStream());
            if (waiter.isAlive()) {
                process.destroy();
                waiter.join(300L);
                return new Result(-1, out, false);
            }
            return new Result(exit[0], out, exit[0] == 0);
        } catch (Throwable t) {
            return null;
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    /** Одинарные кавычки для sh. Пустая строка тоже в кавычках. */
    public static String quote(String raw) {
        if (raw == null) {
            return "''";
        }
        return "'" + raw.replace("'", "'\\''") + "'";
    }

    private static String readFully(InputStream in) {
        try {
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int n;
            while ((n = in.read(chunk)) >= 0) {
                buf.write(chunk, 0, n);
                if (buf.size() > 512 * 1024) {
                    break;
                }
            }
            return new String(buf.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }
}
