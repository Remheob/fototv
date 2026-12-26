package androidx.test.platform.app;
// Minimaler Ersatz, nur für den Test
import android.app.Instrumentation;public class InstrumentationRegistry{static Instrumentation i;public static void registerInstance(Instrumentation x,android.os.Bundle b){i=x;}public static Instrumentation getInstrumentation(){return i;}}
