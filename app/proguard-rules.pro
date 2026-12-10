# kotlinx.serialization ships its own consumer rules; keep generated serializers of app models.
-keepclassmembers @kotlinx.serialization.Serializable class app.codexusage.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
# Strip verbose/debug logging from release builds.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
