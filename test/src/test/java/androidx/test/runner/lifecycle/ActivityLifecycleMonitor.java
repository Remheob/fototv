package androidx.test.runner.lifecycle;
// Minimaler Ersatz, nur für den Test
public interface ActivityLifecycleMonitor{void addLifecycleCallback(ActivityLifecycleCallback c);void removeLifecycleCallback(ActivityLifecycleCallback c);Stage getLifecycleStageOf(android.app.Activity a);java.util.Collection<android.app.Activity> getActivitiesInStage(Stage s);}
