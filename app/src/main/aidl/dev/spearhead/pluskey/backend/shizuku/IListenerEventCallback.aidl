package dev.spearhead.pluskey.backend.shizuku;

oneway interface IListenerEventCallback {
    void onStatusChanged(String statusJson) = 1;
    void onDiagnosticEvent(String eventJson) = 2;
}
