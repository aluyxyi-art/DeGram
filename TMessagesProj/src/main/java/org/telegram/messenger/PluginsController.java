package org.telegram.messenger;

import android.widget.Toast;

import org.mozilla.javascript.Context;
import org.mozilla.javascript.Function;
import org.mozilla.javascript.Scriptable;
import org.mozilla.javascript.ScriptableObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Minimal plugin system: every *.js file in files/plugins is a plugin.
 * A plugin script must define a global object named `plugin`:
 *   var plugin = { id: "x", name: "X", version: "1.0", onLoad: function(){}, onSendMessage: function(text){ return text; } };
 * The global `api` gives plugins safe access: api.log(str), api.toast(str).
 */
public class PluginsController {

    public static class Plugin {
        public String id, name, version;
        public File file;
        public boolean enabled = true;
        Scriptable scope;
        Scriptable obj;
    }

    /** Only these methods are visible to plugins. */
    public static class PluginApi {
        private final String tag;

        PluginApi(String tag) {
            this.tag = tag;
        }

        public void log(String msg) {
            FileLog.d("[plugin " + tag + "] " + msg);
        }

        public void toast(String msg) {
            AndroidUtilities.runOnUIThread(() ->
                    Toast.makeText(ApplicationLoader.applicationContext, msg, Toast.LENGTH_SHORT).show());
        }
    }

    private static volatile PluginsController instance;

    public static PluginsController getInstance() {
        PluginsController local = instance;
        if (local == null) {
            synchronized (PluginsController.class) {
                local = instance;
                if (local == null) {
                    instance = local = new PluginsController();
                }
            }
        }
        return local;
    }

    private final List<Plugin> plugins = new ArrayList<>();

    public File getPluginsDir() {
        File dir = new File(ApplicationLoader.getFilesDirFixed(), "plugins");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public synchronized List<Plugin> getPlugins() {
        return new ArrayList<>(plugins);
    }

    /** Call once at startup (from a background thread). */
    public synchronized void loadAll() {
        plugins.clear();
        File[] files = getPluginsDir().listFiles((d, n) -> n.endsWith(".js"));
        if (files == null) {
            return;
        }
        Arrays.sort(files, Comparator.comparing(File::getName));
        for (File f : files) {
            Plugin p = load(f);
            if (p != null) {
                plugins.add(p);
            }
        }
    }

    /** Install a plugin file (copy into plugins dir) and load it without restarting the app. */
    public synchronized boolean install(File source) {
        try {
            File target = new File(getPluginsDir(), source.getName());
            byte[] data = readAll(source);
            java.io.FileOutputStream out = new java.io.FileOutputStream(target);
            out.write(data);
            out.close();
            Plugin p = load(target);
            if (p == null) {
                target.delete();
                return false;
            }
            for (int i = 0; i < plugins.size(); i++) {
                if (plugins.get(i).id.equals(p.id)) {
                    plugins.remove(i);
                    break;
                }
            }
            plugins.add(p);
            return true;
        } catch (Throwable t) {
            FileLog.e(t);
            return false;
        }
    }

    private Plugin load(File f) {
        Context cx = Context.enter();
        try {
            cx.setOptimizationLevel(-1); // interpreter mode: required on Android (no JVM bytecode generation)
            Scriptable scope = cx.initSafeStandardObjects(); // no access to Java classes from scripts
            ScriptableObject.putProperty(scope, "api", Context.javaToJS(new PluginApi(f.getName()), scope));
            String src = new String(readAll(f), "UTF-8");
            cx.evaluateString(scope, src, f.getName(), 1, null);

            Object o = scope.get("plugin", scope);
            if (!(o instanceof Scriptable)) {
                FileLog.e("plugin " + f.getName() + ": global `plugin` is missing");
                return null;
            }
            Scriptable obj = (Scriptable) o;
            Plugin p = new Plugin();
            p.file = f;
            p.scope = scope;
            p.obj = obj;
            p.id = str(obj, "id", f.getName());
            p.name = str(obj, "name", p.id);
            p.version = str(obj, "version", "?");
            p.enabled = !prefs().getBoolean("off_" + p.id, false);

            Object onLoad = obj.get("onLoad", obj);
            if (onLoad instanceof Function) {
                ((Function) onLoad).call(cx, scope, obj, new Object[0]);
            }
            FileLog.d("plugin loaded: " + p.id + " " + p.version);
            return p;
        } catch (Throwable t) {
            FileLog.e("plugin " + f.getName() + " failed", t);
            return null;
        } finally {
            Context.exit();
        }
    }

    private static android.content.SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("plugins", android.content.Context.MODE_PRIVATE);
    }

    public synchronized void setEnabled(Plugin p, boolean enabled) {
        p.enabled = enabled;
        prefs().edit().putBoolean("off_" + p.id, !enabled).apply();
    }

    public synchronized void remove(Plugin p) {
        plugins.remove(p);
        if (p.file != null) {
            p.file.delete();
        }
        prefs().edit().remove("off_" + p.id).apply();
    }

    private static String str(Scriptable obj, String key, String def) {
        Object v = obj.get(key, obj);
        return v == Scriptable.NOT_FOUND || v == null ? def : Context.toString(v);
    }

    private static byte[] readAll(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        }
    }

    // ---- hooks ----

    /** Lets plugins modify an outgoing text message. Returns the (possibly changed) text. */
    public String onSendMessage(String text) {
        List<Plugin> snapshot = getPlugins();
        for (Plugin p : snapshot) {
            if (!p.enabled) {
                continue;
            }
            Context cx = Context.enter();
            try {
                cx.setOptimizationLevel(-1);
                Object fn = p.obj.get("onSendMessage", p.obj);
                if (fn instanceof Function) {
                    Object r = ((Function) fn).call(cx, p.scope, p.obj, new Object[]{text});
                    if (r instanceof CharSequence) {
                        text = r.toString();
                    }
                }
            } catch (Throwable t) {
                FileLog.e("plugin " + p.id + " onSendMessage failed", t);
            } finally {
                Context.exit();
            }
        }
        return text;
    }
}
