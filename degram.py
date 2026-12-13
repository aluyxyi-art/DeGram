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
import org.telegram.tgnet.NativeByteBuffer;
import org.telegram.tgnet.TLRPC;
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

    public static boolean isDeleted(int account, long dialog, int id) {
        return prefs().contains("del_" + account + "_" + dialog + "_" + id);
    }

    public static String history(int account, long dialog, int id) {
        return prefs().getString("old_" + account + "_" + dialog + "_" + id, null);
    }

    private static void sync(MessagesStorage storage, Runnable work) {
        CountDownLatch latch = new CountDownLatch(1);
        storage.getStorageQueue().postRunnable(() -> {
            try {
                work.run();
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await();
        } catch (InterruptedException e) {
            FileLog.e(e);
        }
    }

    public static void keep(int account, ArrayList<Integer> ids) {
        if (!on("deleted")) return;
        MessagesStorage storage = MessagesStorage.getInstance(account);
        ArrayList<Integer> kept = new ArrayList<>();
        ArrayList<Integer> source = new ArrayList<>(ids);
        sync(storage, () -> {
            try {
                for (Integer id : source) {
                    SQLiteCursor c = storage.getDatabase().queryFinalized(String.format(Locale.US,
                            "SELECT uid FROM messages_v2 WHERE mid = %d AND uid > 0 LIMIT 1", id));
                    if (c.next()) {
                        kept.add(id);
                        prefs().edit().putBoolean("del_" + account + "_" + c.longValue(0) + "_" + id, true).apply();
                    }
                    c.dispose();
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
        ids.removeAll(kept);
    }

    public static void saveOld(int account, TLRPC.Message message) {
        if (!on("edited")) return;
        long dialog = MessageObject.getDialogId(message);
        if (dialog <= 0) return;
        int id = message.id;
        String now = message.message;
        MessagesStorage storage = MessagesStorage.getInstance(account);
        sync(storage, () -> {
            try {
                SQLiteCursor c = storage.getDatabase().queryFinalized(String.format(Locale.US,
                        "SELECT data FROM messages_v2 WHERE mid = %d AND uid = %d LIMIT 1", id, dialog));
                if (c.next()) {
                    NativeByteBuffer data = c.byteBufferValue(0);
                    if (data != null) {
                        TLRPC.Message old = TLRPC.Message.TLdeserialize(data, data.readInt32(false), false);
                        data.reuse();
                        if (old != null && old.message != null && old.message.length() > 0 && !old.message.equals(now)) {
                            String before = history(account, dialog, id);
                            String all = before == null ? old.message : before + "\\\\n\\\\n———\\\\n\\\\n" + old.message;
                            prefs().edit().putString("old_" + account + "_" + dialog + "_" + id, all).apply();
                        }
                    }
                }
                c.dispose();
            } catch (Exception e) {
                FileLog.e(e);
            }
        });
    }
}
''', encoding="utf-8")

C = "messenger/MessagesController.java"
patch(C, r"(TL_update\.TL_updateDeleteMessages update = \(TL_update\.TL_updateDeleteMessages\) baseUpdate;)",
      r"\1\n                DeGram.keep(currentAccount, update.messages);")
patch(C, r"(message = \(\(TL_update\.TL_updateEditMessage\) baseUpdate\)\.message;)",
      r"\1\n                    DeGram.saveOld(currentAccount, message);")
patch(C, r"req\.offline = false;", 'req.offline = DeGram.on("ghost");')
patch(C, r"(void completeReadTask\(ReadTask \w+\) \{)", r'\1\n        if (DeGram.on("ghost")) return;')

patch(C, r"(public boolean sendTyping\([^)]*\) \{)", r'\1\n        if (DeGram.on("typing")) return false;')

M = "ui/Cells/ChatMessageCell.java"
patch(M, r"( +)(timeTextWidth = timeWidth = \(int\) Math\.ceil\(Theme\.chat_timePaint\.measureText\(currentTimeString)",
      r'''\1if (org.telegram.messenger.DeGram.isDeleted(currentAccount, messageObject.getDialogId(), messageObject.getId())) {
\1    android.text.SpannableString mark = new android.text.SpannableString("🗑 удалено  ");
\1    mark.setSpan(new android.text.style.ForegroundColorSpan(0xffff4d5a), 0, mark.length(), 0);
\1    currentTimeString = TextUtils.concat(mark, currentTimeString);
\1}
\1\2''')
patch(M, r"photoImage\.setColorFilter\(null\);",
      '''photoImage.setColorFilter(null);
            if (org.telegram.messenger.DeGram.isDeleted(currentAccount, messageObject.getDialogId(), messageObject.getId())) {
                android.graphics.ColorMatrix gray = new android.graphics.ColorMatrix();
                gray.setSaturation(0);
                photoImage.setColorFilter(new android.graphics.ColorMatrixColorFilter(gray));
            }''')

A = "ui/ChatActivity.java"
patch(A, r"( +)(if \(type == -1\) \{\s+if \(\(selectedObject\.type)",
      r'''\1if (selectedObject.getDialogId() > 0) {
\1    items.add("Копировать ID пользователя");
\1    options.add(9002);
\1    icons.add(R.drawable.msg_copy);
\1    items.add("Копировать ссылку на сообщение");
\1    options.add(9003);
\1    icons.add(R.drawable.msg_copy);
\1}
\1if (org.telegram.messenger.DeGram.history(currentAccount, selectedObject.getDialogId(), selectedObject.getId()) != null) {
\1    items.add("Было до изменения");
\1    options.add(9001);
\1    icons.add(R.drawable.msg_edit);
\1}
\1\2''')
patch(A, r"( +)(case OPTION_COPY: \{)",
      r'''\1case 9002: {
\1    AndroidUtilities.addToClipboard(String.valueOf(selectedObject.getDialogId()));
\1    break;
\1}
\1case 9003: {
\1    AndroidUtilities.addToClipboard("tg://openmessage?user_id=" + selectedObject.getDialogId() + "&message_id=" + selectedObject.getId());
\1    break;
\1}
\1case 9001: {
\1    new android.app.AlertDialog.Builder(getParentActivity(), android.app.AlertDialog.THEME_DEVICE_DEFAULT_DARK)
\1            .setTitle("Было до изменения")
\1            .setMessage(org.telegram.messenger.DeGram.history(currentAccount, selectedObject.getDialogId(), selectedObject.getId()))
\1            .setPositiveButton("OK", null)
\1            .show();
\1    break;
\1}
\1\2''')

S = "ui/SettingsActivity.java"
patch(S, r"( +)(items\.add\(SettingCell\.Factory\.of\(1, IconBackgroundColors\.BLUE\.top)",
      r'\1items.add(SettingCell.Factory.of(100, IconBackgroundColors.PURPLE.top, IconBackgroundColors.PURPLE.bottom, R.drawable.settings_features, "DeGram"));\n\1\2')
patch(S, r"(private void onClick\(UItem item, View view, int position, float x, float y\) \{)",
      r'''\1
        if (item.id == 100) {
            final String[] keys = {"deleted", "edited", "ghost", "typing"};
            final CharSequence[] names = {"Удалённые сообщения", "История изменений", "Ghost Mode", "Скрывать «печатает»"};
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
      r"\1\n        if (isCurrentThemeDark()) return new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR, new int[]{0xff0e0f14, 0xff1b1a24, 0xff121318});")

colors = {
    "windowBackgroundWhite": 0x17181e, "windowBackgroundGray": 0x0f1014,
    "actionBarDefault": 0x1d1e26, "chats_menuBackground": 0x17181e,
    "chat_inBubble": 0x23252e, "chat_outBubble": 0x332d47,
    "chat_messagePanelBackground": 0x1d1e26, "dialogBackground": 0x1d1e26,
}
for name in ("darkblue", "night"):
    p = pathlib.Path(f"TMessagesProj/src/main/assets/{name}.attheme")
    s = p.read_bytes().decode("latin-1")
    for key, rgb in colors.items():
        line = f"{key}={(0xff000000 | rgb) - 2**32}"
        s, n = re.subn(rf"(?m)^{key}=[^\r\n]*", line, s)
        if n == 0:
            s = line + "\n" + s
    p.write_bytes(s.encode("latin-1"))
    print("colors", name)
