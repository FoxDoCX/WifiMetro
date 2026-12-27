package pw.thedrhax.mosmetro;

import java.io.PrintWriter;
import java.io.StringWriter;

public class CrashReportTest {
    public static void main(String[] args) {
        StringWriter data = new StringWriter();
        Throwable error = new IllegalStateException("private-ssid",
                new IllegalArgumentException("https://private-url"));
        CrashReport.write(new PrintWriter(data), error);
        String report = data.toString();
        assert report.contains("IllegalStateException");
        assert report.contains("IllegalArgumentException");
        assert report.contains("CrashReportTest.main");
        assert !report.contains("private-");
        for (int i = 0; i < 10; i++) error = new RuntimeException(error);
        data.getBuffer().setLength(0);
        CrashReport.write(new PrintWriter(data), error);
        assert data.toString().lines().filter(s -> s.equals("java.lang.RuntimeException")).count() == 6;
        System.out.println("5 crash report assertions OK");
    }
}
