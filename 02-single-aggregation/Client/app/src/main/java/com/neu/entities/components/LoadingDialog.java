package com.neu.entities.components;

import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.widget.TextView;
import androidx.annotation.NonNull;
import com.neu.acceleration.R;

public class LoadingDialog extends Dialog {
    public LoadingDialog(@NonNull Context context) {
        super(context, R.style.LoadingDialog);
    }

    private String title = "连 接 代 理 中";

    public void setTitle(String title) {
        this.title = title;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.loading);
        TextView textView = findViewById(R.id.tv_dialog_loading_data);
        textView.setText(title);
        setCanceledOnTouchOutside(false);
    }
}
