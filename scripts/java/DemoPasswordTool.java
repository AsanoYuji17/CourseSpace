import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Private stdin/stdout pipe only. Never use with terminal output or write its output to evidence. */
class DemoPasswordTool {
    public static void main(String[] args) throws Exception {
        var encoder = new BCryptPasswordEncoder();
        try (var input = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
            String password = input.readLine();
            if (password == null || password.isBlank()) throw new IllegalArgumentException("Missing local demonstration secret");
            if (args.length == 2 && args[0].equals("generate")) {
                int count = Integer.parseInt(args[1]);
                if (count != 63) throw new IllegalArgumentException("Expected 63 fictional accounts");
                for (int i = 0; i < count; i++) {
                    String hash = encoder.encode(password);
                    if (!encoder.matches(password, hash)) throw new IllegalStateException("Encoder verification failed");
                    System.out.println(hash);
                }
            } else if (args.length == 1 && args[0].equals("verify")) {
                int count = 0;
                for (String hash; (hash = input.readLine()) != null;) {
                    if (!encoder.matches(password, hash)) throw new IllegalStateException("Local demonstration credential differs");
                    count++;
                }
                System.out.println(count);
            } else throw new IllegalArgumentException("Expected generate or verify");
        }
    }
}
