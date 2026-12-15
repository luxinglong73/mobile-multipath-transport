package com.neu.testgame;

import androidx.appcompat.app.AppCompatActivity;

import android.os.Bundle;
import android.util.Log;
import android.widget.Button;
import android.widget.TextView;

public class MainActivity extends AppCompatActivity {
    Thread sendThread=null;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        final Button button = findViewById(R.id.button);
        final TextView view = findViewById(R.id.hello);
//        int count = 0;

//        SendRunnable send = new SendRunnable(view);
//        Thread sendThread = new Thread(send);
//        sendThread.start();
        Log.i("Main","hello");

        button.setOnClickListener(v -> {
            view.setText("click");
            Log.i("button","click");
            if(sendThread==null)
            {
                sendThread = new Thread(new SendRunnable(view,true));
                sendThread.start();
            }
        });

    }

}