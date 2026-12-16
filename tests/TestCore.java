import br.com.sef100.diagnostic.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
public class TestCore {
  static void bad(String p) { try { Program.parse(p); throw new AssertionError(p); } catch (IllegalArgumentException expected) {} }
  public static void main(String[] args) {
    var p=Program.parse("# sample\nPING | PONG\nWAIT 20\nACK? | ACK:(LOW|HIGH)");
    assert p.size()==3; assert p.get(0).expected.matcher("PONG").matches(); assert p.get(1).waitMs==20;
    assert !p.get(0).expected.matcher("NOT PONG").matches();
    bad("OUT:1 | OK"); bad("OUT:00000000000000000000000X | OK"); bad("PING"); bad("WAIT -1"); bad("OUT:1 | ["); bad("RELE:OFF | OK"); bad("INA ALL | OK"); bad("#empty"); bad("MODE:JSON | OK"); bad("{\"cmd\":\"PING\"} | OK");
    assert Program.bitPattern(24,23).equals("000000000000000000000001");
    assert Program.bitPattern(24,-1).equals("000000000000000000000000");
    LineFramer f=new LineFramer(); List<String> lines=new ArrayList<>();
    for(String s:new String[]{"PO","NG\r","\nOK\nACK:","LOW\r"}) {byte[] b=s.getBytes(StandardCharsets.UTF_8); f.accept(b,b.length,lines::add);}
    assert lines.equals(List.of("PONG","OK","ACK:LOW"));
    assert !f.hasPartialLine();
    byte[] huge=new byte[8193]; Arrays.fill(huge,(byte)'x'); f.accept(huge,huge.length,lines::add);
    try {f.accept(new byte[]{10},1,lines::add); throw new AssertionError();} catch(IllegalStateException expected){}
    f.accept(new byte[]{'O','K',10},3,lines::add); assert lines.get(3).equals("OK");
    System.out.println("Testes de parser, padrões e enquadramento serial: OK");
  }
}
