# The separately packaged instrumentation runner links to this shared AndroidX dependency.
-keep,allowoptimization class androidx.tracing.Trace {
    public static <methods>;
}
