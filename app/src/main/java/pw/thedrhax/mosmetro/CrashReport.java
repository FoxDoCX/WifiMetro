package pw.thedrhax.mosmetro;

import java.io.PrintWriter;

final class CrashReport {
    // Exception messages can contain SSIDs, URLs and credentials. Keep only types and frames.
    static void write(PrintWriter out, Throwable error) {
        for (int cause = 0; cause < 6 && error != null; cause++, error = error.getCause()) {
            out.println(error.getClass().getName());
            StackTraceElement[] frames = error.getStackTrace();
            for (int i = 0; i < Math.min(32, frames.length); i++) {
                out.println("    at " + frames[i]);
            }
        }
    }
}
