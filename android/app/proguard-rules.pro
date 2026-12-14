# Release (R8) rules for :app. Library AARs ship their own consumer rules (Compose, Room,
# OkHttp, Coil, Glance, Health Connect, Play Services wearable); these cover what only this
# module's configuration can break. Entry points named in the merged manifest (activities,
# services, receivers, widgets) are kept by the rules AGP builds from the manifest.

# kotlinx.serialization: the hand-written API client looks serializers up by type
# (decodeFromString<T>), so generated @Serializable companions in the model module must
# survive, including reflective serializer() lookups (upstream guidance).
-keepclassmembers class dev.stammkneipe.makarra.model.** {
    @kotlinx.serialization.Serializable <fields>;
}
-keepclassmembers class **$$serializer {
    <init>(...);
}
-keepclassmembers class *Companion {
    <fields>;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepattributes Signature, InnerClasses, EnclosingMethod, AnnotationDefault, *Annotation*

# Room: the generated database implementation is reached through Database.Builder.
-keep class dev.stammkneipe.makarra.data.MakarraDatabase_Impl { *; }
-keep class dev.stammkneipe.makarra.data.**_Impl { *; }

# kotlinx.coroutines resolves its Main dispatcher through ServiceLoader at runtime; R8's
# ServiceLoader optimization can order that list non-deterministically between builds,
# which breaks foss reproducibility (docs/android/release.md). Keep the entry points.
-keep class kotlinx.coroutines.CoroutineExceptionHandler { *; }
-keep class kotlinx.coroutines.internal.MainDispatcherFactory { *; }
-keep class kotlinx.coroutines.android.AndroidDispatcherFactory { *; }

# Keep the full signature of the watch wire types: both sides of the Data Layer encode
# with the serializers above, and a shrunk field would corrupt a snapshot silently.
-keep class dev.stammkneipe.makarra.model.Watch** { *; }
