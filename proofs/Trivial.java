public class Trivial {
    //@ ensures \result == (x >= 0);
    public static boolean isNonNegative(int x) {
        return x >= 0;
    }
}
