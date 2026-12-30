package com.deathknell.vellumnovel.js;

import com.dokar.quickjs.QuickJs;
import com.dokar.quickjs.QuickJsException;
import com.dokar.quickjs.QuickJsInterruptedException;
import com.dokar.quickjs.QuickJs_jniKt;
import com.dokar.quickjs.binding.FunctionBinding;
import kotlin.coroutines.Continuation;
import kotlin.jvm.internal.Reflection;
import kotlin.reflect.KType;
import kotlinx.coroutines.CoroutineDispatcher;

/**
 * One QuickJS runtime with one door to the app: a function that takes two texts and gives one back.
 * Nothing else of the app or of Java can be reached from a script, and only text goes in and out.
 *
 * It is written in Java and in its own module because the app's Kotlin 2.0 compiler can't read a library
 * built with Kotlin 2.4. The methods that end in a Continuation are suspend functions to Kotlin.
 */
public final class JsRuntime implements AutoCloseable {
    /** The only thing a script can call. It must check everything it is given. */
    public interface Door {
        String knock(String what, String with);
    }

    private static final KType TEXT = Reflection.typeOf(String.class);

    private final QuickJs js;

    /**
     * @param thread every call runs here, and it must be a single thread with a stack well above {@code maxStack}
     * @param maxMemory bytes the script may use in all
     * @param maxStack bytes of native stack the script may use
     */
    public JsRuntime(CoroutineDispatcher thread, long maxMemory, long maxStack, Door door) throws QuickJsException {
        js = QuickJs.Companion.create(thread);
        try {
            js.setMemoryLimit(maxMemory);
            js.setMaxStackSize(maxStack);
            js.defineBinding("__host", (FunctionBinding<String>) args -> {
                String what = args.length > 0 && args[0] instanceof String ? (String) args[0] : "";
                String with = args.length > 1 && args[1] instanceof String ? (String) args[1] : "";
                try {
                    return door.knock(what, with);
                } catch (Throwable e) {
                    // Never let an error of the app itself, with its details, into a script.
                    return "!The app could not do that";
                }
            });
        } catch (Throwable e) {
            js.close();
            throw e;
        }
    }

    /** Runs {@code code}, then everything it left waiting, and stops it for real after {@code limitMs}. */
    public Object run(String code, String name, long limitMs, Continuation<? super String> done) throws QuickJsException {
        js.setEvaluationTimeoutMillis(limitMs);
        return QuickJs_jniKt.evaluate(js, code, TEXT, name, false, done);
    }

    /** The same for code that {@link #compile} made. Only for the app's own code, never for a plugin's. */
    public Object run(byte[] compiled, long limitMs, Continuation<? super String> done) throws QuickJsException {
        js.setEvaluationTimeoutMillis(limitMs);
        return QuickJs_jniKt.evaluate(js, compiled, TEXT, done);
    }

    public byte[] compile(String code, String name) throws QuickJsException {
        return js.compile(code, name, false);
    }

    @Override
    public void close() {
        js.close();
    }

    /** True when the script was stopped because its time was up. */
    public static boolean isTimeUp(Throwable e) {
        return e instanceof QuickJsInterruptedException;
    }

    /** True when the script itself failed. */
    public static boolean isScriptError(Throwable e) {
        return e instanceof QuickJsException;
    }
}
