package br.com.sef100.diagnostic;

import java.util.*;
import java.util.regex.*;

/** Interpreta apenas respostas textuais reconhecíveis, sem inventar valores. */
public final class Readings {
    private static final Pattern MEASUREMENT=Pattern.compile("(?i)(?<![\\w.])([+-]?(?:\\d+(?:[.,]\\d+)?|[.,]\\d+))\\s*(mV|mA|mW|V|A|W)(?![\\w])");
    public static String bits(String line,String key,int n){
        Matcher m=Pattern.compile("(?i)^\\s*(?:(?:OK\\s+)?"+Pattern.quote(key)+"\\s*[:=]\\s*|OK\\s*[: ]\\s*)?([01]{"+n+"})\\s*$").matcher(line);
        return m.matches()?m.group(1):null;
    }
    public static String ack(String line){
        Matcher m=Pattern.compile("(?i)^\\s*(?:OK\\s+)?(?:ACKn?\\s*[:=]\\s*)?(LOW|HIGH)\\s*$").matcher(line);
        return m.matches()?m.group(1).toUpperCase(Locale.ROOT):null;
    }
    public static String model(String line){
        Matcher m=Pattern.compile("(?i)^\\s*(?:OK\\s+)?(?:MODEL\\s*[:=]\\s*)?(P12|P7|P6|P2)\\s*$").matcher(line);
        return m.matches()?m.group(1).toUpperCase(Locale.ROOT):null;
    }
    public static final class Metrics {public Double voltage,current,power;}
    public static Metrics metrics(List<String> lines){
        Metrics m=new Metrics();boolean v=false,a=false,w=false;
        for(String line:lines){
            if(line.trim().matches("(?i)^(ERROR|ERR)\\b.*"))continue;
            Matcher x=MEASUREMENT.matcher(line);
            while(x.find()){
                double d=Double.parseDouble(x.group(1).replace(',','.'));if(!Double.isFinite(d))continue;
                String u=x.group(2).toLowerCase(Locale.ROOT);
                // Respostas ambíguas com múltiplas leituras da mesma grandeza não são exibidas.
                if(u.equals("v")||u.equals("mv")){m.voltage=v?null:(u.equals("mv")?d/1000:d);v=true;}
                else if(u.equals("a")||u.equals("ma")){m.current=a?null:(u.equals("a")?d*1000:d);a=true;}
                else if(u.equals("w")||u.equals("mw")){m.power=w?null:(u.equals("mw")?d/1000:d);w=true;}
            }
        }
        return m;
    }
    public static String format(double d){return String.format(Locale.US,"%.3f",d).replaceAll("0+$","").replaceAll("\\.$","");}
}
