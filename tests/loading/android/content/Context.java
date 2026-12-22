package android.content;

import java.io.File;
import java.lang.reflect.Proxy;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory preferences for the isolated app-source downloader JVM. */
public class Context {
    private final ConcurrentHashMap<String, Object> values = new ConcurrentHashMap<>();
    private final SharedPreferences.Editor editor = (SharedPreferences.Editor) Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class[]{SharedPreferences.Editor.class}, (proxy, method, args) -> {
                if (method.getName().startsWith("put")) values.put((String) args[0], args[1]);
                if (method.getName().equals("remove")) values.remove(args[0]);
                return method.getReturnType() == boolean.class ? true : proxy;
            });
    private final SharedPreferences prefs = (SharedPreferences) Proxy.newProxyInstance(
            getClass().getClassLoader(), new Class[]{SharedPreferences.class}, (proxy, method, args) -> {
                if (method.getName().equals("edit")) return editor;
                if (method.getName().equals("getAll")) return new java.util.HashMap<>(values);
                if (method.getName().equals("contains")) return values.containsKey(args[0]);
                if (method.getName().startsWith("get") && args.length == 2) return values.getOrDefault(args[0], args[1]);
                throw new UnsupportedOperationException(method.getName());
            });

    public SharedPreferences getSharedPreferences(String file, int mode) { return prefs; }
    public Context getApplicationContext() { return this; }
    public File getCacheDir() { return new File(System.getProperty("loading.dir")); }
    public File getNoBackupFilesDir() { return getCacheDir(); }
    public File getFilesDir() { return getCacheDir(); }
}
