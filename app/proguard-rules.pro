# Keep ListenerUserService and its constructors instantiated via reflection by Shizuku (AGENTS.md §7)
-keep class dev.spearhead.pluskey.backend.shizuku.ListenerUserService {
    public <init>();
    public <init>(android.content.Context);
}

# Keep AIDL generated interfaces and stubs
-keep class dev.spearhead.pluskey.backend.shizuku.IListenerService { *; }
-keep class dev.spearhead.pluskey.backend.shizuku.IListenerService$** { *; }
-keep class dev.spearhead.pluskey.backend.shizuku.IListenerEventCallback { *; }
-keep class dev.spearhead.pluskey.backend.shizuku.IListenerEventCallback$** { *; }
