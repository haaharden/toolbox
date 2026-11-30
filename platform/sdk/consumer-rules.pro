# Keep all ToolboxPlugin implementations and no-arg constructors for ServiceLoader discovery under R8
-keep class * implements com.self.toolbox.pluginapi.ToolboxPlugin {
    public <init>();
}
-keep class com.self.toolbox.pluginapi.** { *; }
