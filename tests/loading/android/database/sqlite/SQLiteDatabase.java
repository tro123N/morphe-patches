package android.database.sqlite;

import android.database.Cursor;
import java.lang.reflect.Proxy;

/** An empty fixed database with the required columns. No file or SQLite engine is needed. */
public class SQLiteDatabase {
    public Cursor rawQuery(String query, String[] args) {
        String[] names = {"lat", "long", "id", "type"};
        int[] row = {-1};
        return (Cursor) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{Cursor.class}, (proxy, method, a) -> {
            switch (method.getName()) {
                case "moveToNext": return query.contains("table_info") && ++row[0] < names.length;
                case "getString": return names[row[0]];
                case "getColumnNames": return names;
                case "close": return null;
                default: throw new UnsupportedOperationException(method.getName());
            }
        });
    }
}
