package demo.typer;

import android.app.Instrumentation;
import android.os.Bundle;
import android.util.Base64;
import android.view.accessibility.AccessibilityNodeInfo;
import java.nio.charset.StandardCharsets;

/**
 * Recording helper: sets the focused text field to the given text (`adb shell input text` cannot type Chinese).
 * am instrument -w -e b64 BASE64 demo.typer/.Typer
 */
public class Typer extends Instrumentation {
    private Bundle args;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        args = arguments;
        start();
    }

    @Override
    public void onStart() {
        String text = new String(Base64.decode(args.getString("b64", ""), Base64.DEFAULT), StandardCharsets.UTF_8);
        AccessibilityNodeInfo field = null;
        for (int i = 0; i < 20 && field == null; i++) {
            field = focusedField(getUiAutomation().getRootInActiveWindow());
            if (field == null) android.os.SystemClock.sleep(100);
        }
        boolean ok = false;
        if (field != null) {
            Bundle set = new Bundle();
            set.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text);
            ok = field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, set);
            Bundle end = new Bundle();
            end.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, text.length());
            end.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, text.length());
            field.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, end);
        }
        Bundle result = new Bundle();
        result.putString("ok", String.valueOf(ok));
        finish(ok ? -1 : 0, result);
    }

    private static AccessibilityNodeInfo focusedField(AccessibilityNodeInfo node) {
        if (node == null) return null;
        if (node.isEditable() && node.isFocused()) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = focusedField(node.getChild(i));
            if (found != null) return found;
        }
        return null;
    }
}
