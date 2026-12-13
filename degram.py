import re, pathlib

J = pathlib.Path("TMessagesProj/src/main/java/org/telegram")

def patch(file, pattern, repl):
    p = J / file
    s, n = re.subn(pattern, repl, p.read_text(encoding="utf-8"))
    if n == 0:
        raise SystemExit(f"NOT FOUND in {file}: {pattern}")
    p.write_text(s, encoding="utf-8")
    print("ok", file, n)

(J / "messenger/DeGram.java").write_text('''package org.telegram.messenger;

import android.content.SharedPreferences;
import org.telegram.SQLite.SQLiteCursor;
import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;

public class DeGram {
    public static SharedPreferences prefs() {
        return ApplicationLoader.applicationContext.getSharedPreferences("degram", 0);
    }

    public static boolean on(String key) {
        return prefs().getBoolean(key, false);
    }

    public static void set(String key, boolean value) {
        prefs().edit().putBoolean(key, value).apply();
    }

    // Убирает из списка удаления сообщения личных чатов, чтобы они остались
    public static void keep(int account, ArrayList<Integer> ids) {
        if (!on("deleted")) return;
        MessagesStorage storage = MessagesStorage.getInstance(account);
        CountDownLatch latch = new CountDownLatch(1);
        ArrayList<Integer> kept = new ArrayList<>();
        ArrayList<Integer> source = new ArrayList<>(ids);
        storage.getStorageQueue().postRunnable(() -> {
            try {
                for (Integer id : source) {
                    SQLiteCursor c = storage.getDatabase().queryFinalized(String.format(Locale.US,
                            "SELECT uid FROM messages_v2 WHERE mid = %d AND uid > 0 LIMIT 1", id));
                    if (c.next()) kept.add(id);
                    c.dispose();
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            latch.countDown();
        });
        try {
            latch.await();
        } catch (InterruptedException e) {
            FileLog.e(e);
        }
        ids.removeAll(kept);
    }
}
''', encoding="utf-8")

C = "messenger/MessagesController.java"
patch(C, r"(TL_update\.TL_updateDeleteMessages update = \(TL_update\.TL_updateDeleteMessages\) baseUpdate;)",
      r"\1\n                DeGram.keep(currentAccount, update.messages);")
patch(C, r"req\.offline = false;", 'req.offline = DeGram.on("ghost");')
patch(C, r"(void completeReadTask\(ReadTask \w+\) \{)",
      r'\1\n        if (DeGram.on("ghost")) return;')

S = "ui/SettingsActivity.java"
patch(S, r"( +)(items\.add\(SettingCell\.Factory\.of\(1, IconBackgroundColors\.BLUE\.top)",
      r'\1items.add(SettingCell.Factory.of(100, IconBackgroundColors.PURPLE.top, IconBackgroundColors.PURPLE.bottom, R.drawable.settings_features, "DeGram"));\n\1\2')
patch(S, r"(private void onClick\(UItem item, View view, int position, float x, float y\) \{)",
      r'''\1
        if (item.id == 100) {
            final String[] keys = {"deleted", "ghost"};
            final CharSequence[] names = {"Сохранять удалённые (личные чаты)", "Ghost Mode"};
            boolean[] checked = new boolean[keys.length];
            for (int i = 0; i < keys.length; i++) checked[i] = org.telegram.messenger.DeGram.on(keys[i]);
            new android.app.AlertDialog.Builder(getParentActivity(), android.app.AlertDialog.THEME_DEVICE_DEFAULT_DARK)
                    .setTitle("DeGram")
                    .setMultiChoiceItems(names, checked, (d, i, value) -> org.telegram.messenger.DeGram.set(keys[i], value))
                    .setPositiveButton("OK", null)
                    .show();
            return;
        }''')

T = "ui/ActionBar/Theme.java"
patch(T, r'preferences\.getString\("theme", null\)', 'preferences.getString("theme", "Dark Blue")')
patch(T, r'(getInt\("selectedAutoNightType", )[^;]+;', r"\1AUTO_NIGHT_TYPE_NONE);")
patch(T, r"(public static Drawable getCachedWallpaper(?:NonBlocking)?\(\) \{)",
      r"\1\n        if (isCurrentThemeDark()) return new android.graphics.drawable.ColorDrawable(0xff000000);")
