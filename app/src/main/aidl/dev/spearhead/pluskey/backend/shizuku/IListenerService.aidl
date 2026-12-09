package dev.spearhead.pluskey.backend.shizuku;

import dev.spearhead.pluskey.backend.shizuku.IListenerEventCallback;

interface IListenerService {
    void destroy() = 16777114;
    int protocolVersion() = 1;
    boolean applyConfig(String json) = 2;
    boolean start() = 3;
    void stopListening() = 4;
    String getStatus() = 5;
    void setEventListener(IListenerEventCallback listener) = 6;
    String testAction(String json) = 7;
}
