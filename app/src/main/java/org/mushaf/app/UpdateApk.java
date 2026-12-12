package org.mushaf.app;

import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.os.Build;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

final class UpdateApk {
    private UpdateApk() {}

    enum Verification { VALID, PACKAGE, VERSION, SIGNATURE }

    @SuppressWarnings("deprecation")
    static Verification verify(PackageManager packages, String packageName, File archive, String expectedVersion)
            throws PackageManager.NameNotFoundException {
        int signingFlag = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES
                : PackageManager.GET_SIGNATURES;
        PackageInfo candidate = packages.getPackageArchiveInfo(archive.getAbsolutePath(), signingFlag);
        if (candidate == null || !packageName.equals(candidate.packageName)) return Verification.PACKAGE;
        if (expectedVersion == null || !expectedVersion.equals(candidate.versionName)) return Verification.VERSION;

        PackageInfo installed = packages.getPackageInfo(packageName, signingFlag);
        if (versionCode(candidate) <= versionCode(installed)) return Verification.VERSION;

        Set<Signature> candidateSigners = currentSigners(candidate);
        return !candidateSigners.isEmpty() && candidateSigners.equals(currentSigners(installed))
                ? Verification.VALID : Verification.SIGNATURE;
    }

    @SuppressWarnings("deprecation")
    private static Set<Signature> currentSigners(PackageInfo info) {
        if (Build.VERSION.SDK_INT < 28) return nonemptySet(info.signatures);

        SigningInfo signing = info.signingInfo;
        if (signing == null) return Collections.emptySet();
        if (signing.hasMultipleSigners()) return nonemptySet(signing.getApkContentsSigners());

        Signature[] history = signing.getSigningCertificateHistory();
        // The last certificate is the current signer. This update channel requires the same current signer.
        if (history == null || history.length == 0 || history[history.length - 1] == null) {
            return Collections.emptySet();
        }
        return Collections.singleton(history[history.length - 1]);
    }

    private static Set<Signature> nonemptySet(Signature[] signatures) {
        if (signatures == null) return Collections.emptySet();
        Set<Signature> signers = new HashSet<>(Arrays.asList(signatures));
        if (signers.contains(null) || signers.size() != signatures.length) return Collections.emptySet();
        return signers;
    }

    @SuppressWarnings("deprecation")
    private static long versionCode(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }
}
