-keepattributes SourceFile,LineNumberTable

# MediaPipe Tasks Text / TFLite JNI
-keep class com.google.mediapipe.tasks.text.** { *; }
-keep class com.google.mediapipe.tasks.core.** { *; }
-keep class com.google.mediapipe.framework.** { *; }
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.mediapipe.** { *; }
-keep class com.kyant.backdrop.** { *; }
-keep class org.schabi.newpipe.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keepclassmembers class com.google.protobuf.** {
    <fields>;
}

# Room entities, DAOs and generated classes
-keep class com.zerowaste.music.core.db.** { *; }
-keepclassmembers class * extends androidx.room.RoomDatabase {
    protected <methods>;
}
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep @androidx.room.Database class * { *; }
-keep class androidx.room.RoomDatabase_Impl { *; }
-keep class androidx.room.Room_Database { *; }
-dontwarn androidx.room.paging.**

# Media3
-keep class androidx.media3.session.** { *; }
-keep class androidx.media3.exoplayer.** { *; }
-keep class androidx.media3.common.** { *; }
-dontwarn androidx.media3.decoder.**

-keep class com.zerowaste.music.MainActivity { *; }
-keep class com.zerowaste.music.player.PlaybackService { *; }
-keep class com.zerowaste.music.voice.VoiceHeadsetTriggerActivity { *; }
-keep class com.zerowaste.music.voice.ZeroWasteVoiceInteractionService { *; }
-keep class com.zerowaste.music.voice.ZeroWasteVoiceInteractionSessionService { *; }

-dontwarn com.google.ai.edge.litertlm.Backend$CPU
-dontwarn com.google.ai.edge.litertlm.Backend$GPU
-dontwarn com.google.ai.edge.litertlm.Backend$NPU
-dontwarn com.google.ai.edge.litertlm.Backend
-dontwarn com.google.ai.edge.litertlm.EmbeddingEngine
-dontwarn com.google.ai.edge.litertlm.EmbeddingEngineConfig
-dontwarn com.google.ai.edge.litertlm.EmbeddingOptions
-dontwarn com.google.ai.edge.litertlm.EmbeddingResponse
-dontwarn com.google.ai.edge.litertlm.InputData$Text
-dontwarn com.google.auto.value.extension.memoized.Memoized
-dontwarn com.google.mediapipe.proto.CalculatorProfileProto$CalculatorProfile
-dontwarn com.google.mediapipe.proto.GraphTemplateProto$CalculatorGraphTemplate

# NewPipeExtractor / Rhino optional JVM classes
-dontwarn com.google.re2j.Matcher
-dontwarn com.google.re2j.Pattern
-dontwarn java.beans.BeanDescriptor
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
-dontwarn javax.script.AbstractScriptEngine
-dontwarn javax.script.Bindings
-dontwarn javax.script.Compilable
-dontwarn javax.script.CompiledScript
-dontwarn javax.script.Invocable
-dontwarn javax.script.ScriptContext
-dontwarn javax.script.ScriptEngine
-dontwarn javax.script.ScriptEngineFactory
-dontwarn javax.script.ScriptException
-dontwarn javax.script.SimpleBindings
-dontwarn jdk.dynalink.CallSiteDescriptor
-dontwarn jdk.dynalink.DynamicLinker
-dontwarn jdk.dynalink.DynamicLinkerFactory
-dontwarn jdk.dynalink.NamedOperation
-dontwarn jdk.dynalink.Namespace
-dontwarn jdk.dynalink.NamespaceOperation
-dontwarn jdk.dynalink.Operation
-dontwarn jdk.dynalink.RelinkableCallSite
-dontwarn jdk.dynalink.StandardNamespace
-dontwarn jdk.dynalink.StandardOperation
-dontwarn jdk.dynalink.linker.GuardedInvocation
-dontwarn jdk.dynalink.linker.GuardingDynamicLinker
-dontwarn jdk.dynalink.linker.LinkRequest
-dontwarn jdk.dynalink.linker.LinkerServices
-dontwarn jdk.dynalink.linker.TypeBasedGuardingDynamicLinker
-dontwarn jdk.dynalink.linker.support.CompositeTypeBasedGuardingDynamicLinker
-dontwarn jdk.dynalink.linker.support.Guards
-dontwarn jdk.dynalink.support.ChainedCallSite
