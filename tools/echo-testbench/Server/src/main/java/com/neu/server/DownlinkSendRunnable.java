package com.neu.server;

import java.net.Socket;

public class DownlinkSendRunnable implements Runnable{
        private Socket socket;
        public DownlinkSendRunnable(Socket socket){
            this.socket = socket;
        }
        @Override
        public void run() {

        }
}
