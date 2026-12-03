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

# LiteRT-LM native code looks up its Kotlin API and multimodal subclasses by
# literal JNI names, including InputData$Audio even for text embeddings.
-keep class com.google.ai.edge.litertlm.** { *; }

# WorkbookFactory discovers these implementations via META-INF/services.
-keep,allowoptimization class org.apache.poi.hssf.usermodel.HSSFWorkbookFactory {
    public <init>();
}
-keep,allowoptimization class org.apache.poi.xssf.usermodel.XSSFWorkbookFactory {
    public <init>();
}

# XMLBeans dispatches to the schema holder and constructors by generated names.
# Keep dynamic entry points, not the entire OOXML schema API: the bundled lite
# schemas intentionally omit unused types referenced by some interface methods.
-keep,allowoptimization class org.apache.poi.schemas.ooxml.system.ooxml.TypeSystemHolder {
    public static ** typeSystem;
}
-keep,allowoptimization class org.openxmlformats.schemas.spreadsheetml.**.impl.** {
    public <init>(org.apache.xmlbeans.SchemaType);
}
-keepnames class org.openxmlformats.schemas.**
-keepnames class com.microsoft.schemas.**
