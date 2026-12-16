import br.com.sef100.diagnostic.Readings;
import java.util.*;
public class TestReadings {
 public static void main(String[] args){
  assert Readings.bits("IN:1010101010101010","IN",16).equals("1010101010101010");
  assert Readings.bits("IN:101","IN",16)==null;
  assert Readings.bits("ERROR:1010101010101010","IN",16)==null;
  assert Readings.ack("ACK:LOW").equals("LOW");
  assert Readings.ack("ACK:unknown")==null;
  assert Readings.model("MODEL:P7").equals("P7");
  var m=Readings.metrics(List.of("24.02 V; 0.1854 A; 4450 mW"));
  assert m.voltage==24.02; assert Math.abs(m.current-185.4)<0.00001; assert m.power==4.45;
  assert Readings.metrics(List.of("24.0")).voltage==null;
  assert Readings.metrics(List.of("5 V 24 V")).voltage==null;
  assert Readings.metrics(List.of("ERROR: 7 mA")).current==null;
  assert Readings.format(0).equals("0");
  assert Readings.format(24).equals("24");
  System.out.println("Leituras da API: OK");
 }
}
