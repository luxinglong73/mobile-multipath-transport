package com.neu.entities.components;

import android.graphics.drawable.Drawable;
import androidx.core.content.ContextCompat;
import com.neu.acceleration.R;

public class App {

    private int uid;
    private String label;
    private String packageName;
    private Drawable icon;

    public App(int uid, String label, String packageName, Drawable icon) {
        this.uid = uid;
        this.label =label;
        this.packageName = packageName;
        this.icon = icon;
    }

    public int getUid() {
        return uid;
    }

    public void setUid(int uid) {
        this.uid = uid;
    }

    public String getLabel() {
        return label;
    }

    public void setLabel(String label) {
        this.label = label;
    }

    public String getPackageName() {
        return packageName;
    }

    public void setPackageName(String packageName) {
        this.packageName = packageName;
    }

    public Drawable getIcon() {
        return icon;
    }

    public void setIcon(Drawable icon) {
        this.icon = icon;
    }
    public static App allApp=new App(0,"allApp",null, ContextCompat.getDrawable(MainActivity.getContext(), R.drawable.catchall));

}

