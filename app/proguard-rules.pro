# The API 102 framework resolves the module entry point by name from xposed/java_init.list.
-keep class tw.fatminmin.xposed.minminguard.next.SystemFrameworkModule { *; }

# Native LSPlant runtime loads these bridge classes by fully qualified name and
# resolves callback methods by their Java names. Preserve every member and nested type.
-keep class tw.fatminmin.xposed.minminguard.next.blocker.RuntimeHookBridge { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.RuntimeHookBridge$* { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.ActivityBlockingBridge { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.ActivityBlockingBridge$* { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.ApiBlockingTestBridge { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.ApiBlockingTestBridge$* { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.ApiBlockingRuntimeBridge { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.ApiBlockingRuntimeBridge$* { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.NameBlockingBridge { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.NameBlockingBridge$* { *; }

# Callback methods are selected reflectively from the runtime bridge.
-keep class tw.fatminmin.xposed.minminguard.next.blocker.ApiHookCallback { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.MAdserveConstructorCallback { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.OnelouderHookCallback { *; }

# Core rule descriptors used by the runtime and shared preference/configuration code.
-keep class tw.fatminmin.xposed.minminguard.next.Common { *; }
-keep class tw.fatminmin.xposed.minminguard.next.FrameworkInfo { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.Blocker { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.adnetwork.** { *; }
-keep class tw.fatminmin.xposed.minminguard.next.blocker.custom_mod.NextMedia { *; }
