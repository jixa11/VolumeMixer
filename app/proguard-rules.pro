# The ADB helper is started by name with app_process (see HelperClient.writeScript).
-keep class io.github.volumemixer.helper.Helper {
    public static void main(java.lang.String[]);
}
