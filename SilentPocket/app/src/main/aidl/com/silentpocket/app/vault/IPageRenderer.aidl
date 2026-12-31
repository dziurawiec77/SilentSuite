package com.silentpocket.app.vault;

import android.os.ParcelFileDescriptor;
import android.graphics.Bitmap;

interface IPageRenderer {
    int open(in ParcelFileDescriptor document);
    Bitmap render(int index);
}
