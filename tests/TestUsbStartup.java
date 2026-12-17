import br.com.sef100.diagnostic.UsbStartup;
import java.io.IOException;
import java.util.*;
public class TestUsbStartup {
    static final class Link implements UsbStartup.Link {
        int sends,readyAt,reads;long clock;boolean fail;
        Link(int readyAt){this.readyAt=readyAt;}
        public long now(){return clock;}
        public void sendQuery()throws IOException{if(fail)throw new IOException("USB removido");sends++;}
        public List<String> receive(int ms){
            clock+=ms;reads++;
            if(sends>=readyAt)return List.of("IN=0000000000000000");
            return List.of("BOOT","IN=101","ERROR");
        }
        public void note(String s){}
    }
    public static void main(String[] args)throws Exception{
        Link first=new Link(1);
        assert UsbStartup.awaitReady(first,4,1500).equals("IN=0000000000000000");
        assert first.sends==1;
        Link delayed=new Link(3);
        assert UsbStartup.awaitReady(delayed,4,1500).startsWith("IN=");
        assert delayed.sends==3;
        Link absent=new Link(99);
        try{UsbStartup.awaitReady(absent,4,1500);throw new AssertionError("Timeout esperado");}catch(IOException expected){assert expected.getMessage().contains("4 sondagens");}
        assert absent.sends==4;
        Link detached=new Link(1);detached.fail=true;
        try{UsbStartup.awaitReady(detached,4,1500);throw new AssertionError("Falha USB esperada");}catch(IOException expected){assert expected.getMessage().equals("USB removido");}
        assert detached.sends==0;
        System.out.println("Inicialização USB: resposta imediata, boot tardio, timeout e remoção: OK");
    }
}
