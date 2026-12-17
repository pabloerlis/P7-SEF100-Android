package br.com.sef100.diagnostic;

import java.io.IOException;
import java.util.List;

/** Confirma prontidão com uma consulta sem escrita, mantendo a mesma porta aberta. */
public final class UsbStartup {
    private UsbStartup(){}
    public interface Link {
        long now();
        void sendQuery() throws IOException;
        List<String> receive(int timeoutMs) throws IOException;
        void note(String message);
    }
    public static String awaitReady(Link link,int attempts,int timeoutMs)throws IOException {
        if(attempts<1||timeoutMs<1)throw new IllegalArgumentException("Limites inválidos");
        for(int attempt=1;attempt<=attempts;attempt++){
            link.note("Sondagem IN? "+attempt+"/"+attempts);
            link.sendQuery();
            long deadline=link.now()+timeoutMs;
            while(link.now()<deadline){
                int wait=(int)Math.min(50,Math.max(1,deadline-link.now()));
                for(String raw:link.receive(wait)){
                    String line=raw.trim();
                    if(line.matches("IN=[01]{16}"))return line;
                }
            }
            link.note("IN? sem resposta válida na sondagem "+attempt);
        }
        throw new IOException("Porta abriu, mas firmware não respondeu IN=16 bits após "+attempts+" sondagens na mesma conexão; confira baud e terminador");
    }
}
