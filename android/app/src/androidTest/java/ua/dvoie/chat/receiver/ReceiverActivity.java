package ua.dvoie.chat.receiver;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import java.io.InputStream;
import java.util.ArrayList;

/** Читає все, чим поділились, і повертає тесту «назва|тип|байтів» (Java без Kotlin: у цьому процесі є лише тестовий APK). */
public class ReceiverActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ArrayList<Uri> uris = new ArrayList<>();
        Intent i = getIntent();
        Uri one = i.getParcelableExtra(Intent.EXTRA_STREAM);
        if (Intent.ACTION_SEND.equals(i.getAction())) { if (one != null) uris.add(one); }   // без файлу — лише текст (запрошення)
        else uris = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
        ArrayList<String> out = new ArrayList<>();
        for (Uri u : uris) {
            try (InputStream s = getContentResolver().openInputStream(u); Cursor c = getContentResolver().query(u, null, null, null, null)) {
                long n = 0; int r; byte[] buf = new byte[65536];
                while ((r = s.read(buf)) > 0) n += r;
                c.moveToFirst();
                out.add(c.getString(c.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) + "|" + getContentResolver().getType(u) + "|" + n);
            } catch (Exception e) { out.add("ERR " + e); }
        }
        sendBroadcast(new Intent("ua.dvoie.chat.test.RECEIVED").setPackage("ua.dvoie.chat").putExtra("type", i.getType()).putExtra("text", i.getStringExtra(Intent.EXTRA_TEXT)).putStringArrayListExtra("items", out));
        finish();
    }
}
