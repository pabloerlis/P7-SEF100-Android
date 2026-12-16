package br.com.sef100.diagnostic;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Consumer;

/** Delimitação CR/LF, com descarte integral de linha excedente. */
public final class LineFramer {
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    private boolean overflow;
    public boolean hasPartialLine() { return overflow || buffer.size() > 0; }
    public void reset() { buffer.reset(); overflow = false; }
    public void accept(byte[] bytes, int length, Consumer<String> sink) {
        for (int i=0;i<length;i++) {
            int b=bytes[i]&255;
            if (b==10 || b==13) {
                if (overflow) { reset(); throw new IllegalStateException("Linha RX excedeu 8192 bytes"); }
                if (buffer.size()>0) {
                    String line=new String(buffer.toByteArray(), StandardCharsets.UTF_8);
                    buffer.reset(); sink.accept(line);
                }
            } else if (!overflow) {
                if (buffer.size()>=8192) { buffer.reset(); overflow=true; }
                else buffer.write(b);
            }
        }
    }
}
