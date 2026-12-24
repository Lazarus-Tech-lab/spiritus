# Spiritus — правила R8 для release (#6).
# kotlinx.serialization и OkHttp приносят свои правила в AAR/JAR (META-INF/proguard, META-INF/com.android.tools),
# здесь — только то, что им не видно.

# Сериализуемые DTO: имена полей = JSON-ключи; companion с serializer() нужен для decodeFromString<T>().
-keep,includedescriptorclasses class ru.spiritus.android.**$$serializer { *; }
-keepclassmembers class ru.spiritus.android.** {
    *** Companion;
}
-keepclasseswithmembers class ru.spiritus.android.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Стек-трейсы в логах и отчётах — с номерами строк.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# OkHttp тянет опциональные TLS-провайдеры, которых нет на Android.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# #467: libwebrtc ходит в Java из JNI по именам классов и методов.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
