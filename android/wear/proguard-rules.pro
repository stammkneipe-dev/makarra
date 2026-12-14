# Release (R8) rules for :wear. Library AARs ship their own consumer rules (Wear Compose,
# Tiles/ProtoLayout, Health Services, Play Services wearable); these cover this module.
# Entry points named in the manifest (the activity, tile service, listener services) are
# kept by the rules AGP builds from the manifest.

# kotlinx.serialization watch wire types: the phone decodes what the watch encodes.
-keepclassmembers class dev.stammkneipe.makarra.model.Watch** {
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
