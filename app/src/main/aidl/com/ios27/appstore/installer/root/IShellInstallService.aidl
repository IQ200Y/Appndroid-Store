package com.ios27.appstore.installer.root;

import android.os.ParcelFileDescriptor;
import com.ios27.appstore.installer.root.IShellProgressCallback;

interface IShellInstallService {
    void destroy() = 16777114;

    String createInstallSession(String installerPackage) = 1;

    String writeInstallSplit(
        String sessionId,
        String splitName,
        long sizeBytes,
        in ParcelFileDescriptor pfd,
        IShellProgressCallback callback
    ) = 2;

    String commitInstallSession(String sessionId) = 3;

    void abandonInstallSession(String sessionId) = 4;

    String uninstallPackage(String packageName) = 5;
}
