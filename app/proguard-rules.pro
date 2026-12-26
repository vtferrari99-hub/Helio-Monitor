# Escuta "Hélio" (0.54.0): o Vosk fala com a biblioteca nativa pelo JNA, que acha as classes pelo nome.
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.** { public *; }
-keep class org.vosk.** { *; }
-dontwarn java.awt.**

# Cérebro do Hélio (0.69.0): o LiteRT-LM cria objetos Kotlin a partir do código nativo (JNI), que acha as classes pelo nome.
-keep class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**

# Chat Campo (0.95.0): o ARCore fala com o componente de RA do Google por JNI e reflexão.
-keep class com.google.ar.** { *; }
-dontwarn com.google.ar.**

# Óculos Ray-Ban Meta (0.99.0): o kit da Meta conversa com o app Meta AI por IPC e reflexão; o ML Kit e o ZXing ficam inteiros.
-keep class com.meta.wearable.** { *; }
-dontwarn com.meta.wearable.**
-dontwarn com.google.mlkit.**
-dontwarn com.google.zxing.**

# Wallet (1.2.0): o Bouncy Castle tem um leitor de certificados por LDAP (javax.naming) que o Android não tem e o Hélio não usa.
-dontwarn javax.naming.**
