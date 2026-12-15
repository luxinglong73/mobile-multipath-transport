package com.neu.server;


public class Relay {
    public static void main(String[] args) {
        MyServerSocket myServerSocket = new MyServerSocket();
        if (myServerSocket != null){
            myServerSocket.run();
        }
    }
}

/**
 * splb Relay
 */
