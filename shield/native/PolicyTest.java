package local.shield;
public class PolicyTest {
    public static void main(String[] args) {
        if (!Policy.allowed(1,0,0) || Policy.allowed(1,0,1) || Policy.allowed(1,31,-1)
                || !Policy.allowed(1,31,8388608) || Policy.allowed(1,31,8388609)
                || Policy.allowed(0,31,0) || !Policy.allowed(1,32,35)
                || !Policy.allowed(1,64,1) || Policy.allowed(1,2,1)) throw new AssertionError();
        System.out.println("PASS 9 host JNI policy checks");
    }
}
