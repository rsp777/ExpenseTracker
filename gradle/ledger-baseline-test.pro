# Error Prone references this compiler-only type from test dependency metadata.
-dontwarn javax.lang.model.element.Modifier

# The host runner selects this opt-in test by its class name.
-keep,allowoptimization class com.tracker.expensetracker.data.local.LedgerBaselineDeviceTest {
    @org.junit.Test <methods>;
}
