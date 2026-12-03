# Optional Log4j build-time annotations. They don't contribute Android behavior.
-dontwarn aQute.bnd.annotation.baseline.BaselineIgnore
-dontwarn aQute.bnd.annotation.spi.ServiceConsumer
-dontwarn aQute.bnd.annotation.spi.ServiceProvider
-dontwarn edu.umd.cs.findbugs.annotations.Nullable
-dontwarn edu.umd.cs.findbugs.annotations.SuppressFBWarnings

# Log4j's guarded OSGi service-loading path is not used on Android.
-dontwarn org.osgi.framework.Bundle
-dontwarn org.osgi.framework.BundleContext
-dontwarn org.osgi.framework.FrameworkUtil
-dontwarn org.osgi.framework.ServiceReference

# PDFBox Android documents this codec as optional and checks for it.
# This experiment doesn't change Swiffle's PDF renderer or native library set.
-dontwarn com.gemalto.jp2.JP2Decoder
-dontwarn com.gemalto.jp2.JP2Encoder

# Firebase discovers these ML Kit providers by manifest class name and calls
# getDeclaredConstructor(). R8 must preserve the reflected no-arg entry point.
-keep,allowoptimization class com.google.mlkit.common.internal.CommonComponentRegistrar {
    public <init>();
}
-keep,allowoptimization class com.google.mlkit.vision.common.internal.VisionCommonRegistrar {
    public <init>();
}
