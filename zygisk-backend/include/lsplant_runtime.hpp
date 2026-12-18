#pragma once

#include <jni.h>

// Initializes the process-local ART hook engine. Call only after the Zygisk
// package policy has selected the process. The backend must remain resident
// after an attempted initialization because LSPlant may have installed ART hooks.
bool initializeLsPlant(JNIEnv *env);

// Starts the isolated Java-hook proof only for the dedicated test package.
// The worker waits until ActivityThread has an Application and then uses that
// application's ClassLoader to locate the app-owned target and callback classes.
bool startJavaHookTest(JNIEnv *env, const char *packageName);

// Starts the shared WebView.loadUrl hooks when URL filtering is enabled or the
// selected app contains Og AdWebView. Og uses this same hook pair, never a
// second hook on WebView methods.
bool startWebViewUrlFilter(JNIEnv *env, const char *packageName, bool urlFilterEnabled);

// Starts the process-local Google Ad SDK API-hook proof for the dedicated HookTest app.
bool startApiBlockingTest(JNIEnv *env, const char *packageName);

// Starts the process-local Activity.onCreate hook for every selected package.
// It blocks known SDK interstitial Activity class prefixes and user-defined
// prefixes, independent of the per-app WebView URL-filter preference.
bool startActivityBlocking(JNIEnv *env, const char *packageName);

// Starts the production v3 API-rule registry through the v4 LSPlant runtime
// for every selected app process. The worker loads the module's runtime bridge
// after the target Application and settings URI grant become available.
bool startApiBlocking(JNIEnv *env, const char *packageName);

// Starts the process-local name-based ad-view blocker. Hooks ViewGroup.addView,
// Activity.setContentView and LayoutInflater.inflate via the module's LSPlant bridge.
bool startNameBlocking(JNIEnv *env, const char *packageName);
