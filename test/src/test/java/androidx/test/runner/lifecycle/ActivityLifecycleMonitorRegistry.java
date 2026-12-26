package androidx.test.runner.lifecycle;
// Minimaler Ersatz, nur für den Test
public class ActivityLifecycleMonitorRegistry{static ActivityLifecycleMonitor m;public static ActivityLifecycleMonitor getInstance(){return m;}public static void registerInstance(ActivityLifecycleMonitor x){m=x;}}
