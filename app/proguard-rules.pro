# kotlinx.serialization: keep generated serializers (navigation routes, JSON models)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}

# dnsjava: compile-time-only annotations and optional slf4j binding / JNDI / JNA resolver config
-dontwarn lombok.**
-dontwarn org.slf4j.impl.**
-dontwarn javax.naming.**
-dontwarn com.sun.jna.**
-dontwarn sun.net.spi.nameservice.**
-dontwarn org.xbill.DNS.spi.**
# dnsjava looks up record types and resolver config reflectively
-keep class org.xbill.DNS.** { *; }
