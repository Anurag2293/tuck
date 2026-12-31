package dev.anurag.tuck;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.WindowManager;
import java.util.Base64;

public final class TransferActivity extends Activity {
    private static final String ACCOUNT = "dev.anurag.tuck.account";
    private static final String ORIGINAL = "dev.anurag.tuck";

    static boolean trusted(PackageManager manager, String pkg) {
        String certificate = switch (pkg) {
            case ORIGINAL -> "1zOvIIeAstP/A1FbhD8jMzETMETFTkUrO8IrrXXfNXQ=";
            case ACCOUNT -> "MAZzsZZTh/LTmt+SZ6uSO5vRQl6HnvvZZVDZLF2yY1U=";
            default -> null;
        };
        return certificate != null && manager.hasSigningCertificate(pkg,
            Base64.getDecoder().decode(certificate), PackageManager.CERT_INPUT_SHA256);
    }

    private boolean allowed() {
        return ORIGINAL.equals(getPackageName()) && ACCOUNT.equals(getCallingPackage())
            && trusted(getPackageManager(), ACCOUNT);
    }

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (!allowed()) { finish(); return; }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        Vault vault = Notes.get(this).vault;
        String page = vault.page();
        String email = getIntent().getStringExtra("email");
        if (page.isEmpty() || email == null || email.isEmpty()) {
            setResult(RESULT_FIRST_USER);
            finish();
            return;
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle("Share Notion with Tuck Account?")
            .setMessage("Use this connection for " + email + " on Android and web? Tuck Account will encrypt the token on Convex. This app will stay connected.")
            .setNegativeButton("Cancel", (d,i) -> finish())
            .setOnCancelListener(d -> finish())
            .setPositiveButton("Share connection", (d,i) -> {
                if (allowed() && page.equals(vault.page())) {
                    try {
                        setResult(RESULT_OK, new Intent().putExtra("parent", page).putExtra("token", vault.token()));
                    } catch (Exception e) {
                        setResult(RESULT_FIRST_USER);
                    }
                }
                finish();
            }).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }
}
