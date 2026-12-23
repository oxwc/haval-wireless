package com.google.android.projection.transport;

import java.io.IOException;
import java.net.ServerSocket;

public interface ServerSocketProvider {
    ServerSocket getServerSocket() throws IOException;
}
