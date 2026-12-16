package br.com.sef100.diagnostic;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Programa editável: ENVIO | expressão regular da resposta; WAIT milissegundos. */
public final class Program {
    public static final int MAX_STEPS = 512;
    public static final class Step {
        public final String command;
        public final Pattern expected;
        public final int waitMs;
        private Step(String command, Pattern expected, int waitMs) {
            this.command = command; this.expected = expected; this.waitMs = waitMs;
        }
    }
    public static String validateCommand(String command) {
        if (command.isEmpty() || command.length() > 512 || command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0)
            throw new IllegalArgumentException("Comando vazio, multilinha ou maior que 512 caracteres");
        for (int i = 0; i < command.length(); i++) {
            char c = command.charAt(i);
            if (c < 32 || c > 126) throw new IllegalArgumentException("Use comandos ASCII imprimíveis");
        }
        // Somente comandos de texto; não permite mudar para outro modo.
        if (command.trim().startsWith("{") || command.trim().startsWith("[") || command.trim().matches("(?i)MODE\\s*:\\s*JSON.*"))
            throw new IllegalArgumentException("Somente modo TEXTO");
        // Exclui comandos fora do escopo.
        if (Pattern.compile("(?i)\\bRELE\\b|\\bINA\\s+ALL\\b").matcher(command).find())
            throw new IllegalArgumentException("Comando fora do escopo desta versão");
        if (command.startsWith("OUT:") && !command.substring(4).matches("[01]{24}"))
            throw new IllegalArgumentException("OUT exige exatamente 24 bits binários");
        return command;
    }
    public static List<Step> parse(String source) {
        if (source.length() > 65536) throw new IllegalArgumentException("Programa muito longo");
        List<Step> steps = new ArrayList<>();
        String[] lines = source.split("\\r?\\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            try {
                if (line.startsWith("WAIT ")) {
                    int ms = Integer.parseInt(line.substring(5).trim());
                    if (ms < 0 || ms > 60000) throw new IllegalArgumentException("WAIT deve estar entre 0 e 60000");
                    steps.add(new Step(null, null, ms));
                } else {
                    int split = line.indexOf(" | ");
                    if (split < 0) throw new IllegalArgumentException("Use COMANDO | regex");
                    String cmd = validateCommand(line.substring(0, split).trim());
                    String regex = line.substring(split + 3).trim();
                    if (regex.isEmpty() || regex.length() > 512) throw new IllegalArgumentException("Regex vazia ou longa");
                    steps.add(new Step(cmd, Pattern.compile(regex), 0));
                }
                if (steps.size() > MAX_STEPS) throw new IllegalArgumentException("Máximo de 512 etapas");
            } catch (IllegalArgumentException e) { throw new IllegalArgumentException("Linha " + (i+1) + ": " + e.getMessage()); }
        }
        if (steps.isEmpty()) throw new IllegalArgumentException("Programa vazio");
        return steps;
    }
    public static String bitPattern(int n, int index) {
        if (n < 1 || index < -1 || index >= n) throw new IllegalArgumentException("Índice inválido");
        StringBuilder b = new StringBuilder(n);
        for (int i=0;i<n;i++) b.append(i==index?'1':'0');
        return b.toString();
    }
}
