package com.neu.server;

import java.io.IOException;

public class Send {
    public static void main(String[] args) {
        TestSocket testSocket = new TestSocket();
        try {
            testSocket.init();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
}
