# KernelSight ProGuard / R8 rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class dev.husoelrey.kernelsight.service.** { *; }
-dontwarn kotlin.annotations.**
