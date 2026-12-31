package dev.anurag.tuck;

import android.app.*;
import android.content.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;
import static dev.anurag.tuck.Notes.*;

/** Menus and dialogs. */
final class Panels {
    final MainActivity app;
    final Notes notes;
    final Skin skin;

    Panels(MainActivity app) {
        this.app=app;
        skin=app.skin;
        notes=Notes.get(app);
    }

    private EditText input(LinearLayout form,String hint,String text,int type) {
        EditText e=new EditText(app);
        e.setHint(hint);
        e.setSingleLine();
        e.setTypeface(Skin.text);
        e.setTextSize(16);
        e.setInputType(InputType.TYPE_CLASS_TEXT|type);
        e.setText(text);
        e.setMinHeight(skin.dp(52));
        form.addView(e);
        return e;
    }

    private LinearLayout form() {
        LinearLayout form=skin.column();
        form.setPadding(skin.dp(20),skin.dp(12),skin.dp(20),0);
        return form;
    }

    void settings() {
        if (app.getApplication() instanceof Notes.AccountHost host) {
            host.account(app);
            return;
        }
        LinearLayout form=form();
        form.addView(skin.label("Your notes and the pages under the one you choose stay the same on both sides, including edits and deletions. "
            +"Your Notion connection needs Read, Insert and Update content.",15,skin.dim));
        EditText page=input(form,"Parent page link or ID",notes.vault.page(),InputType.TYPE_TEXT_VARIATION_URI);
        EditText token=input(form,"Internal connection token","",InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setSaveEnabled(false);
        token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        ScrollView scroll=new ScrollView(app);
        scroll.addView(form);
        AlertDialog.Builder builder=new AlertDialog.Builder(app).setTitle("Notion")
            .setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Save",null);
        if (!notes.vault.page().isEmpty()) builder.setNeutralButton("Disconnect",(d,i)->connect("",""));
        AlertDialog dialog=builder.create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(-1).setOnClickListener(v->{
            String id=Notion.pageId(page.getText().toString());
            String secret=token.getText().toString().trim();
            if (id.isEmpty()) { page.setError("Paste a page link or ID"); return; }
            if (!secret.matches("[!-~]+")) { token.setError("Enter a token without spaces"); return; }
            token.setText("");
            dialog.dismiss();
            connect(id,secret);
        });
    }

    private void connect(String page,String token) {
        disk.execute(()->{
            try {
                notes.configure(page,token);
                if (notes.queueAll(true)) app.schedule();
                app.runOnUiThread(app.shelf::load);
                app.say(page.isEmpty()?"Notion disconnected":"Notion connected. Sending your notes.",null,null);
            } catch (Exception e) { app.message("Could not update secure storage"); }
        });
    }

    void link() {
        Editor e=app.editor;
        String was=e.linkNow();
        LinearLayout form=form();
        EditText url=input(form,"https://",was==null?"":was,InputType.TYPE_TEXT_VARIATION_URI);
        AlertDialog.Builder b=new AlertDialog.Builder(app).setTitle("Link").setView(form)
            .setPositiveButton("Save",(d,i)->{
                String s=url.getText().toString().trim();
                if (!s.isEmpty() && !s.matches("(?i)[a-z][a-z0-9+.-]*:.*")) s="https://"+s;
                e.link(s.isEmpty()?null:s);
            }).setNegativeButton(was==null?"Cancel":"Remove",was==null?null:(d,i)->e.link(null));
        if (was!=null) b.setNeutralButton("Open",(d,i)->app.open(was));
        AlertDialog dialog=b.create();
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        dialog.show();
        url.requestFocus();
    }

    /** The menu behind the dots while writing or editing. */
    void page() {
        if (app.open==null) { page(null); return; }
        app.flush();
        String id=app.open.id;
        disk.execute(()->{
            Note n=notes.get(id);
            app.runOnUiThread(()->{ if (n!=null && !app.isDestroyed()) page(n); });
        });
    }

    private void page(Note n) {
        Doc doc=app.editor.doc.copy();
        String count=doc.words()+(doc.words()==1?" word, ":" words, ")+doc.body().length()+" characters";
        Sheet s=new Sheet(skin,null,n==null?count:count+"\n"+state(n));
        s.row(R.drawable.ic_search,"Find and replace",app::showFind);
        if (n!=null) s.row(R.drawable.ic_pin,n.pinned?"Unpin":"Pin",()->disk.execute(()->notes.pin(Set.of(n.id),!n.pinned)));
        if (!doc.blank()) {
            s.row(R.drawable.ic_copy,"Copy text",()->copy(doc.plain()));
            s.row(R.drawable.ic_code,"Copy as Markdown",()->copy(doc.markdown()));
            s.row(R.drawable.ic_share,"Share",()->share(doc.plain()));
        }
        if (n!=null) {
            s.row(R.drawable.ic_duplicate,"Duplicate",()->disk.execute(()->{
                notes.duplicate(n.id);
                app.settle();
                app.say("Duplicated",null,null);
            }));
            notion(s,n);
        }
        if (n!=null || !doc.blank()) s.row(R.drawable.ic_trash,"Delete",skin.accent,app::deletePage);
        s.show();
    }

    static String state(Note n) {
        return switch (n.state) {
            case LOCAL -> "On this device";
            case QUEUED, SENDING -> "Waiting to reach Notion";
            case SENT -> n.partial?"In Notion. View only here, because it has content Tuck can’t edit.":!n.stale()?"In Notion":n.remote.isEmpty()?"Edited since it was sent to Notion":"In Notion, latest edit waiting";
            case CHECK -> "May already be in Notion. Check before sending again.";
            case AUTH -> "Notion refused access. Check the token, the page and its permissions.";
            case FAILED -> "Notion rejected this note";
            default -> n.state;
        };
    }

    private void notion(Sheet s,Note n) {
        boolean known=!n.remote.isEmpty(), idle=!List.of(QUEUED,SENDING).contains(n.state);
        if (known) s.row(R.drawable.ic_open,"Open in Notion",()->app.open("https://www.notion.so/"+n.remote.replace("-","")));
        if (!idle) return;
        if (known && !SENT.equals(n.state)) s.row(R.drawable.ic_send,"Try Notion again",()->send(Set.of(n.id),false));
        if (!known && !SENT.equals(n.state)) s.row(R.drawable.ic_send,notes.vault.page().isEmpty()?"Connect Notion":"Send to Notion",()->{
            if (notes.vault.page().isEmpty()) settings(); else if (CHECK.equals(n.state)) again(n); else send(Set.of(n.id),false);
        });
        if (known && !SENT.equals(n.state) || !known && n.stale())
            s.row(R.drawable.ic_send,"Send as a new page",()->again(n));
    }

    private void again(Note n) {
        new AlertDialog.Builder(app).setTitle("Send as a new page?")
            .setMessage("Notion may already have a copy of this note. This adds another one.")
            .setNegativeButton("Cancel",null).setPositiveButton("Send",(d,i)->send(Set.of(n.id),true)).show();
    }

    void send(Collection<String> ids,boolean fresh) {
        String page=notes.vault.page();
        if (page.isEmpty()) { settings(); return; }
        disk.execute(()->{
            for (String id:ids) notes.queue(id,page,fresh);
            app.schedule();
            app.say("Sending to Notion",null,null);
            app.runOnUiThread(app.shelf::load);
        });
    }

    void copy(String text) {
        app.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Note",text));
        app.say("Copied",null,null);
    }

    void share(String text) {
        app.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT,text),null));
    }

    void theme() {
        if (android.os.Build.VERSION.SDK_INT<31) return;
        UiModeManager m=app.getSystemService(UiModeManager.class);
        int[] modes={UiModeManager.MODE_NIGHT_AUTO,UiModeManager.MODE_NIGHT_NO,UiModeManager.MODE_NIGHT_YES};
        SharedPreferences p=app.getPreferences(0);
        new AlertDialog.Builder(app).setTitle("Appearance")
            .setSingleChoiceItems(new String[]{"Follow the phone","Light","Dark"},p.getInt("theme",0),(d,i)->{
                p.edit().putInt("theme",i).apply();
                d.dismiss();
                m.setApplicationNightMode(modes[i]);
            }).show();
    }
}
