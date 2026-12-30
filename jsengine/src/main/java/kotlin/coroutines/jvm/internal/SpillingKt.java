package kotlin.coroutines.jvm.internal;

/**
 * quickjs-kt is built with Kotlin 2.4, whose coroutines call this one function. It came with the Kotlin 2.2
 * library, and the app still ships 2.0.21. It only clears variables that are not needed any more.
 *
 * Delete this file when the app moves to Kotlin 2.2 or newer. The build then says "duplicate class".
 */
public final class SpillingKt {
    private SpillingKt() {}

    public static Object nullOutSpilledVariable(Object value) {
        return null;
    }
}
