package org.telegram.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.PluginsController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Settings screen "Плагины": shows installed plugins, lets the user add a .js file,
 * switch a plugin on/off and delete it.
 */
public class PluginsActivity extends BaseFragment {

    private static final int REQUEST_PICK_PLUGIN = 7301;

    private LinearLayout listLayout;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle("Плагины");
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout root = new FrameLayout(context);
        root.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        fragmentView = root;

        ScrollView scroll = new ScrollView(context);
        listLayout = new LinearLayout(context);
        listLayout.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP));
        root.addView(scroll, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        rebuild(context);
        return fragmentView;
    }

    private void rebuild(Context context) {
        if (listLayout == null) {
            return;
        }
        listLayout.removeAllViews();

        // "Add plugin" row
        TextView add = new TextView(context);
        add.setText("+ Добавить плагин (.js)");
        add.setTextSize(16);
        add.setTextColor(0xFF3390EC);
        add.setTypeface(Typeface.DEFAULT_BOLD);
        add.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(16), AndroidUtilities.dp(20), AndroidUtilities.dp(16));
        add.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        add.setOnClickListener(v -> pickFile());
        listLayout.addView(add, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        TextView hint = new TextView(context);
        hint.setText("Плагины запускаются внутри приложения. Устанавливай только те, которым доверяешь.");
        hint.setTextSize(13);
        hint.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        hint.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(10), AndroidUtilities.dp(20), AndroidUtilities.dp(10));
        listLayout.addView(hint, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        java.util.List<PluginsController.Plugin> plugins = PluginsController.getInstance().getPlugins();
        if (plugins.isEmpty()) {
            TextView empty = new TextView(context);
            empty.setText("Плагинов пока нет");
            empty.setTextSize(15);
            empty.setGravity(Gravity.CENTER);
            empty.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
            empty.setPadding(0, AndroidUtilities.dp(40), 0, AndroidUtilities.dp(40));
            listLayout.addView(empty, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
            return;
        }

        for (PluginsController.Plugin p : plugins) {
            listLayout.addView(createRow(context, p), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        }
    }

    private View createRow(Context context, PluginsController.Plugin p) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        row.setPadding(AndroidUtilities.dp(20), AndroidUtilities.dp(12), AndroidUtilities.dp(12), AndroidUtilities.dp(12));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);

        TextView title = new TextView(context);
        title.setText(p.name);
        title.setTextSize(16);
        title.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        texts.addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        TextView sub = new TextView(context);
        sub.setText("v" + p.version + " · " + p.id);
        sub.setTextSize(13);
        sub.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText));
        texts.addView(sub, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        row.addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f));

        Switch toggle = new Switch(context);
        toggle.setChecked(p.enabled);
        toggle.setOnCheckedChangeListener((b, checked) -> PluginsController.getInstance().setEnabled(p, checked));
        row.addView(toggle, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        TextView delete = new TextView(context);
        delete.setText("Удалить");
        delete.setTextSize(14);
        delete.setTextColor(0xFFE53935);
        delete.setPadding(AndroidUtilities.dp(14), AndroidUtilities.dp(8), AndroidUtilities.dp(8), AndroidUtilities.dp(8));
        delete.setOnClickListener(v -> {
            PluginsController.getInstance().remove(p);
            rebuild(context);
        });
        row.addView(delete, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT));

        return row;
    }

    private void pickFile() {
        try {
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("*/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(Intent.createChooser(intent, "Выбери файл плагина (.js)"), REQUEST_PICK_PLUGIN);
        } catch (Throwable t) {
            FileLog.e(t);
            Toast.makeText(getParentActivity(), "Не удалось открыть выбор файла", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_PICK_PLUGIN || resultCode != Activity.RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        final Uri uri = data.getData();
        final Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        final String name = queryName(activity, uri);
        if (name == null || !name.toLowerCase().endsWith(".js")) {
            Toast.makeText(activity, "Нужен файл с расширением .js", Toast.LENGTH_LONG).show();
            return;
        }
        Utilities.globalQueue.postRunnable(() -> {
            boolean ok = false;
            File tmp = new File(activity.getCacheDir(), name);
            try (InputStream in = activity.getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int n;
                while (in != null && (n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
                out.flush();
                ok = PluginsController.getInstance().install(tmp);
            } catch (Throwable t) {
                FileLog.e(t);
            } finally {
                tmp.delete();
            }
            final boolean result = ok;
            AndroidUtilities.runOnUIThread(() -> {
                Toast.makeText(activity, result ? "Плагин установлен" : "Ошибка: файл не является плагином", Toast.LENGTH_LONG).show();
                rebuild(activity);
            });
        });
    }

    private static String queryName(Context context, Uri uri) {
        try (Cursor c = context.getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    return c.getString(idx);
                }
            }
        } catch (Throwable t) {
            FileLog.e(t);
        }
        String last = uri.getLastPathSegment();
        return last;
    }
}
