package sosimulator.sec;

public final class Permissions {
    private Permissions() {}

    /** 0750 -> "rwxr-x---" */
    public static String toSymbolic(int mode) {
        String rwx = "rwx";
        StringBuilder sb = new StringBuilder();
        for (int i = 8; i >= 0; i--)
            sb.append((mode & (1 << i)) != 0 ? rwx.charAt((8 - i) % 3) : '-');
        return sb.toString();
    }

    public static String toOctal(int mode) { return String.format("%03o", mode); }

    /** "750" -> 0750 */
    public static int parseOctal(String s) {
        if (!s.matches("[0-7]{3}"))
            throw new IllegalArgumentException("Permissão inválida (use 3 dígitos octais, ex.: 750): " + s);
        return Integer.parseInt(s, 8);
    }
}
