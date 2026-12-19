# kotlinx.serialization (project files are JSON)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.industrial.simulator.**$$serializer { *; }
-keepclassmembers class com.industrial.simulator.** { *** Companion; }
-keepclasseswithmembers class com.industrial.simulator.** { kotlinx.serialization.KSerializer serializer(...); }
-keepclassmembers enum com.industrial.simulator.model.** { *; }
-keepclassmembers enum com.industrial.simulator.** { *; }
