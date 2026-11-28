import java.io.Console;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public class GenerateCampusCoreHash {
    public static void main(String[] args) {
        Console console = System.console();
        if (console == null) {
            System.err.println("Run this directly in Terminal, not through an IDE.");
            System.exit(1);
        }
        char[] password = console.readPassword("Enter new admin password: ");
        String hash = new BCryptPasswordEncoder().encode(new String(password));
        System.out.println("BCrypt hash: " + hash);
        java.util.Arrays.fill(password, '\0');
    }
}
