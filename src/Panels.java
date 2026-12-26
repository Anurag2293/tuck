package dev.anurag.tuck;

import android.app.*;
import android.content.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.*;
import static dev.anurag.tuck.Notes.*;

final class Panels {
    final MainActivity app;
    final Notes notes;

    Panels(MainActivity app) {
        this.app=app;
        notes=Notes.get(app);
    }

    void settings() {
        LinearLayout form=new LinearLayout(app);
        form.setOrientation(LinearLayout.VERTICAL);
        int pad=app.dp(20);
        form.setPadding(pad,pad,pad,pad);
        TextView help=new TextView(app);
        help.setText("Share a regular Notion page with a dedicated internal connection that can insert content. Each note creates a subpage. Saving these settings won’t upload earlier notes.");
        form.addView(help);
        EditText page=new EditText(app);
        page.setHint("Parent page link or ID");
        page.setSingleLine();
        page.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        page.setText(notes.vault.page());
        form.addView(page);
        EditText token=new EditText(app);
        token.setHint("Internal connection token");
        token.setSingleLine();
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setSaveEnabled(false);
        token.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        form.addView(token);
        ScrollView scroll=new ScrollView(app);
        scroll.addView(form);
        AlertDialog.Builder builder=new AlertDialog.Builder(app).setTitle("Notion")
            .setView(scroll).setNegativeButton("Cancel",null).setPositiveButton("Save",null);
        if (!notes.vault.page().isEmpty()) builder.setNeutralButton("Disconnect",null);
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
        dialog.getButton(-3).setOnClickListener(v->{
            dialog.dismiss();
            connect("","");
        });
    }

    void connect(String page,String token) {
        disk.execute(()->{
            try {
                notes.configure(page,token);
                app.runOnUiThread(()->{
                    app.refresh();
                    app.message(page.isEmpty() ? "Disconnected" : "Saved. Access is checked on first send.");
                });
            } catch (Exception e) { app.message("Could not update secure storage"); }
        });
    }

    void detail(Note n) {
        String info=switch(n.state) {
            case CHECK -> "Delivery uncertain. Check Notion first. Sending again may create a duplicate.";
            case AUTH -> "Check your token, destination and page access before retrying.";
            case FAILED -> "Notion rejected the request. Copy the text to a new draft to make changes.";
            case QUEUED -> "Waiting for network or retry. Your copy is safe here.";
            default -> n.state;
        };
        TextView text=new TextView(app);
        text.setText(n.body);
        text.setTextIsSelectable(true);
        text.setTextSize(18);
        int pad=app.dp(22);
        text.setPadding(pad,pad,pad,pad);
        ScrollView scroll=new ScrollView(app);
        scroll.addView(text);
        AlertDialog.Builder dialog=new AlertDialog.Builder(app).setTitle(info).setView(scroll)
            .setNegativeButton("Close",null).setNeutralButton("Copy",(d,i)->
                app.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Note",n.body)));
        if (!Arrays.asList(SENT,SENDING,QUEUED).contains(n.state)) {
            dialog.setPositiveButton("Send…",(d,i)->confirm(n));
        }
        dialog.show();
    }

    void confirm(Note n) {
        String page=notes.vault.page();
        if (page.isEmpty()) { settings(); return; }
        new AlertDialog.Builder(app).setTitle("Send to Notion?")
            .setMessage("Create a new subpage under "+page+"?"+(CHECK.equals(n.state) ?
                "\nA copy may already exist." : ""))
            .setNegativeButton("Cancel",null).setPositiveButton("Send",(d,i)->disk.execute(()->{
                if (notes.transition(n.id,n.state,QUEUED,page)) app.schedule();
                app.runOnUiThread(()->{ if (app.book!=null) app.book.load(); });
            })).show();
    }
}
