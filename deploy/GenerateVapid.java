import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

/**
 * VAPID 키(P-256)를 만들어 .env에 바로 쓴다. 비밀키는 출력하지 않고, 이미 값이 있으면 바꾸지 않는다.
 * 사용: java GenerateVapid.java .env   (docs/deploy.md)
 */
public class GenerateVapid {

    private static final String PUBLIC = "VAPID_PUBLIC_KEY=";
    private static final String PRIVATE = "VAPID_PRIVATE_KEY=";

    public static void main(String[] args) throws Exception {
        Path env = Path.of(args[0]);
        List<String> lines = new ArrayList<>(Files.readAllLines(env));
        for (String line : lines) {
            if (hasValue(line, PUBLIC) || hasValue(line, PRIVATE)) {
                System.err.println("이미 VAPID 키가 있어 바꾸지 않았습니다. 키를 바꾸면 기존 구독이 모두 무효가 됩니다.");
                System.exit(1);
            }
        }

        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair pair = generator.generateKeyPair();
        ECPublicKey publicKey = (ECPublicKey) pair.getPublic();

        // 공개키는 압축하지 않은 점(0x04 + X + Y, 65바이트), 비밀키는 32바이트 정수다.
        byte[] point = new byte[65];
        point[0] = 4;
        System.arraycopy(fixed(publicKey.getW().getAffineX()), 0, point, 1, 32);
        System.arraycopy(fixed(publicKey.getW().getAffineY()), 0, point, 33, 32);
        String publicText = encode(point);
        String privateText = encode(fixed(((ECPrivateKey) pair.getPrivate()).getS()));

        set(lines, PUBLIC, publicText);
        set(lines, PRIVATE, privateText);
        // 기존 파일에 덮어써서 파일 권한을 유지한다.
        Files.write(env, lines);
        System.out.println("공개키: " + publicText);
        System.out.println("길이: 공개키 " + publicText.length() + "자, 비밀키 " + privateText.length() + "자");
    }

    private static boolean hasValue(String line, String key) {
        return line.startsWith(key) && line.length() > key.length();
    }

    private static byte[] fixed(BigInteger value) {
        byte[] bytes = value.toByteArray();
        byte[] result = new byte[32];
        int length = Math.min(bytes.length, 32);
        System.arraycopy(bytes, bytes.length - length, result, 32 - length, length);
        return result;
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static void set(List<String> lines, String key, String value) {
        int index = lines.indexOf(key);
        if (index >= 0) {
            lines.set(index, key + value);
        } else {
            lines.add(key + value);
        }
    }
}
