-keep class com.devson.vedinsta.nativeengine.NativeEngine {
    *;
}
-keepclasseswithmembernames,includedescriptorclasses class com.devson.vedinsta.nativeengine.** {
    native <methods>;
}
