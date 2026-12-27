package com.linkvideo.parser;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.widget.Toast;

public final class UpdateInstallReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !UpdateInstaller.ACTION_INSTALL_RESULT.equals(intent.getAction())) return;
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmation = AndroidCompat.confirmationIntent(intent);
            if (confirmation != null) {
                confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(confirmation);
                return;
            }
            status = PackageInstaller.STATUS_FAILURE;
        }
        context = LocalizedActivity.localized(context);
        String detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        InstallOutcome.Result outcome = InstallOutcome.fromStatus(status, detail,
                context.getString(R.string.update_install_success), context.getString(R.string.update_install_canceled));
        if (outcome.kind() == InstallOutcome.Kind.FAILED) {
            String message = context.getString(R.string.update_install_failed);
            if (detail != null && !detail.trim().isEmpty()) message += " · " + detail.substring(0, Math.min(160, detail.length()));
            outcome = new InstallOutcome.Result(InstallOutcome.Kind.FAILED, message);
        }
        UpdateStateStore.saveInstallOutcome(context, outcome);
        if (outcome.kind() == InstallOutcome.Kind.SUCCESS) UpdateStateStore.clearVerifiedDownload(context);
        Toast.makeText(context, outcome.message(), Toast.LENGTH_LONG).show();
        if (outcome.kind() != InstallOutcome.Kind.SUCCESS) {
            Intent update = new Intent().setClassName(context,
                    context.getPackageName() + ".UpdateActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            context.startActivity(update);
        }
    }
}
