import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

public class H {
    public static void main(String[] a) {
        System.out.println(new BCryptPasswordEncoder(12).encode(a[0]));
    }
}
