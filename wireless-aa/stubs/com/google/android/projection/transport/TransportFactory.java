package com.google.android.projection.transport;

import android.content.Context;
import android.os.Parcelable;
import com.google.android.projection.protocol.Transport;

public class TransportFactory {
    public interface Callback {
        void onConnected(Transport transport);
        void onDisconnected();
    }
    public interface FactoryHandle {
        void interrupt();
    }
    public static class TcpConnectionSocketOptions {
        public boolean enableSendNoDelay = true;
        public int readSocketBufferSize = 16384;
        public int readTimeoutInMillis = 10000;
    }
    public static class Builder {
        public Builder setContext(Context ctx) { return this; }
        public Builder setServerSocketProvider(ServerSocketProvider p) { return this; }
        public Builder setTcpConnectionSocketOptions(TcpConnectionSocketOptions opts) { return this; }
        public TransportFactory build() { return new TransportFactory(); }
    }
    public static Builder builder() { return new Builder(); }
    public FactoryHandle open(Parcelable device, Callback cb) { return null; }
    public void shutdown() {}
}
