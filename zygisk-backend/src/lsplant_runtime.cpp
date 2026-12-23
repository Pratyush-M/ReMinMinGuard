#include "lsplant_runtime.hpp"
#include "reminminguard_signer_config.h"

#include <android/log.h>
#include <dobby.h>
#include <jni.h>
#include <sys/mman.h>
#include <unistd.h>
#include <xdl.h>

#include <cstdint>
#include <mutex>
#include <string>
#include <string_view>
#include <thread>
#include <chrono>
#include <initializer_list>
#include <vector>

#include <lsplant.hpp>

namespace {

constexpr char kTag[] = "ReMinMinGuard-LSPlant";
constexpr char kHookTestPackage[] = "com.reminminguard.hooktest";
constexpr char kHookTargetClass[] = "com.reminminguard.hooktest.HookTarget";
constexpr char kHookCallbackClass[] = "com.reminminguard.hooktest.HookCallbacks";
constexpr char kHookTargetMethod[] = "calculate";
constexpr char kHookCallbackMethod[] = "onCalculate";
constexpr char kModulePackage[] = "io.github.reminminguard.app";
constexpr char kUrlBridgeClass[] =
        "tw.fatminmin.xposed.minminguard.next.blocker.RuntimeHookBridge";
constexpr char kActivityBlockingBridgeClass[] =
        "tw.fatminmin.xposed.minminguard.next.blocker.ActivityBlockingBridge";
constexpr char kApiBlockingTestPackage[] = "com.reminminguard.hooktest";
constexpr char kApiBlockingTestBridgeClass[] =
        "tw.fatminmin.xposed.minminguard.next.blocker.ApiBlockingTestBridge";
constexpr char kApiBlockingRuntimeBridgeClass[] =
        "tw.fatminmin.xposed.minminguard.next.blocker.ApiBlockingRuntimeBridge";
constexpr char kNameBlockingBridgeClass[] =
        "tw.fatminmin.xposed.minminguard.next.blocker.NameBlockingBridge";

#if defined(REMINMINGUARD_DIAGNOSTICS)
#define LSPLANT_LOGI(...) __android_log_print(ANDROID_LOG_INFO, kTag, __VA_ARGS__)
#define LSPLANT_LOGW(...) __android_log_print(ANDROID_LOG_WARN, kTag, __VA_ARGS__)
#define LSPLANT_LOGE(...) __android_log_print(ANDROID_LOG_ERROR, kTag, __VA_ARGS__)
#else
#define LSPLANT_LOGI(...) do { } while (0)
#define LSPLANT_LOGW(...) do { } while (0)
#define LSPLANT_LOGE(...) do { } while (0)
#endif

void *g_art_handle = nullptr;
std::mutex g_init_mutex;
bool g_init_attempted = false;
bool g_init_succeeded = false;

std::mutex g_hook_test_mutex;
bool g_hook_test_worker_started = false;
jobject g_hook_target_method = nullptr;
jobject g_hook_callback_object = nullptr;
jobject g_hook_callback_method = nullptr;
jobject g_hook_backup_method = nullptr;
jclass g_hook_callback_class = nullptr;

std::mutex g_url_filter_mutex;
bool g_url_filter_worker_started = false;
struct UrlHookReferences {
    jobject target_method = nullptr;
    jobject callback_object = nullptr;
    jobject callback_method = nullptr;
    // LSPlant owns this global reference and consumes it during UnHook.
    jobject backup_method = nullptr;
    jclass callback_class = nullptr;
};
std::vector<UrlHookReferences> g_url_filter_hook_references;

std::mutex g_activity_blocking_mutex;
bool g_activity_blocking_worker_started = false;
struct ActivityHookReferences {
    jobject target_method = nullptr;
    jobject callback_object = nullptr;
    jobject callback_method = nullptr;
    // LSPlant owns this global reference and consumes it during UnHook.
    jobject backup_method = nullptr;
    jclass callback_class = nullptr;
};
std::vector<ActivityHookReferences> g_activity_hook_references;

std::mutex g_api_test_mutex;
bool g_api_test_worker_started = false;

std::mutex g_name_blocking_mutex;
bool g_name_blocking_worker_started = false;
struct RuntimeHookReferences {
    jobject target_method = nullptr;
    jobject callback_object = nullptr;
    jobject callback_method = nullptr;
    // LSPlant owns this global backup reference and consumes it in UnHook.
    jobject backup_method = nullptr;
    jclass callback_class = nullptr;
};
std::vector<RuntimeHookReferences> g_runtime_hook_references;

void clearException(JNIEnv *env, const char *where);

jboolean JNICALL nativeInstallRuntimeMethodHook(
        JNIEnv *env, jobject /*bridge*/, jobject targetExecutable,
        jobject callbackObject, jobject callbackMethod) {
    if (env == nullptr || targetExecutable == nullptr
            || callbackObject == nullptr || callbackMethod == nullptr) {
        LSPLANT_LOGE("event=runtime_hook_install_result success=0 reason=invalid_jni_argument");
        return JNI_FALSE;
    }

    std::lock_guard<std::mutex> lock(g_api_test_mutex);
    for (const RuntimeHookReferences &existing : g_runtime_hook_references) {
        if (existing.target_method != nullptr
                && env->IsSameObject(existing.target_method, targetExecutable) == JNI_TRUE) {
            return JNI_TRUE;
        }
    }

    RuntimeHookReferences references;
    references.target_method = env->NewGlobalRef(targetExecutable);
    references.callback_object = env->NewGlobalRef(callbackObject);
    references.callback_method = env->NewGlobalRef(callbackMethod);
    jclass callbackClassLocal = env->GetObjectClass(callbackObject);
    references.callback_class = callbackClassLocal == nullptr ? nullptr
            : reinterpret_cast<jclass>(env->NewGlobalRef(callbackClassLocal));
    if (callbackClassLocal != nullptr) env->DeleteLocalRef(callbackClassLocal);
    if (references.target_method == nullptr || references.callback_object == nullptr
            || references.callback_method == nullptr || references.callback_class == nullptr) {
        clearException(env, "runtime_hook_create_global_refs");
        if (references.target_method) env->DeleteGlobalRef(references.target_method);
        if (references.callback_object) env->DeleteGlobalRef(references.callback_object);
        if (references.callback_method) env->DeleteGlobalRef(references.callback_method);
        if (references.callback_class) env->DeleteGlobalRef(references.callback_class);
        return JNI_FALSE;
    }

    jobject backup = lsplant::Hook(env, targetExecutable, callbackObject, callbackMethod);
    clearException(env, "runtime_hook_lsplant_Hook");
    if (backup == nullptr) {
        env->DeleteGlobalRef(references.target_method);
        env->DeleteGlobalRef(references.callback_object);
        env->DeleteGlobalRef(references.callback_method);
        env->DeleteGlobalRef(references.callback_class);
        return JNI_FALSE;
    }

    // Some callbacks (currently Onelouder.setVisibility) must invoke the original
    // method after changing arguments. Supply LSPlant's generated backup when the
    // callback exposes the optional setBackup(Method) method. Constructor and
    // ordinary suppress-only callbacks intentionally do not need this setter.
    jclass callbackClass = env->GetObjectClass(callbackObject);
    jmethodID setBackup = callbackClass == nullptr ? nullptr
            : env->GetMethodID(callbackClass, "setBackup", "(Ljava/lang/reflect/Method;)V");
    if (env->ExceptionCheck()) env->ExceptionClear(); // Optional callback contract.
    if (setBackup != nullptr) {
        jclass reflectedMethodClass = env->FindClass("java/lang/reflect/Method");
        const bool backupIsMethod = reflectedMethodClass != nullptr
                && env->IsInstanceOf(backup, reflectedMethodClass) == JNI_TRUE;
        if (backupIsMethod) {
            env->CallVoidMethod(callbackObject, setBackup, backup);
            clearException(env, "runtime_hook_set_callback_backup");
        } else {
            LSPLANT_LOGE("event=runtime_hook_backup_type_mismatch");
        }
        if (reflectedMethodClass != nullptr) env->DeleteLocalRef(reflectedMethodClass);
    }
    if (callbackClass != nullptr) env->DeleteLocalRef(callbackClass);

    // LSPlant returns a global backup reference and owns its lifetime until UnHook.
    references.backup_method = backup;
    g_runtime_hook_references.push_back(references);
    return JNI_TRUE;
}

bool makeCodePageWritableExecutable(void *target, size_t length) {
    if (target == nullptr || length == 0) return false;

    const long pageSizeValue = sysconf(_SC_PAGESIZE);
    if (pageSizeValue <= 0) return false;

    const uintptr_t pageSize = static_cast<uintptr_t>(pageSizeValue);
    const uintptr_t address = reinterpret_cast<uintptr_t>(target);
    const uintptr_t pageStart = address & ~(pageSize - 1U);
    const uintptr_t endAddress = address + static_cast<uintptr_t>(length);
    if (endAddress < address) return false;
    const uintptr_t pageEnd = (endAddress + pageSize - 1U) & ~(pageSize - 1U);
    if (pageEnd < pageStart) return false;

    return mprotect(reinterpret_cast<void *>(pageStart),
                    static_cast<size_t>(pageEnd - pageStart),
                    PROT_READ | PROT_WRITE | PROT_EXEC) == 0;
}

void *inlineHooker(void *target, void *replacement) {
    // This follows LSPlant's upstream Android test setup: make the ART code page
    // writable/executable before Dobby patches it. The selected process retains
    // this backend for the process lifetime, so any installed trampolines remain valid.
    const long pageSizeValue = sysconf(_SC_PAGESIZE);
    if (pageSizeValue <= 0
            || !makeCodePageWritableExecutable(
                    target, static_cast<size_t>(pageSizeValue))) {
        LSPLANT_LOGE("event=inline_hook_failed reason=mprotect target=%p", target);
        return nullptr;
    }

    void *original = nullptr;
    const int status = DobbyHook(target, replacement, &original);
    if (status != RS_SUCCESS || original == nullptr) {
        LSPLANT_LOGE("event=inline_hook_failed reason=dobby status=%d target=%p", status, target);
        return nullptr;
    }
    return original;
}

bool inlineUnhooker(void *target) {
    return DobbyDestroy(target) == RT_SUCCESS;
}

void *resolveArtSymbol(std::string_view symbol) {
    if (g_art_handle == nullptr || symbol.empty()) return nullptr;
    const std::string name(symbol);

    void *address = xdl_sym(g_art_handle, name.c_str(), nullptr);
    if (address == nullptr) {
        address = xdl_dsym(g_art_handle, name.c_str(), nullptr);
    }
    return address;
}

void *resolveArtSymbolPrefix(std::string_view prefix) {
    // xDL exposes exact-name lookup, not a safe prefix resolver. Returning null
    // avoids selecting an incompatible overloaded ART symbol by guesswork.
    (void) prefix;
    return nullptr;
}

void clearException(JNIEnv *env, const char *where) {
    if (env != nullptr && env->ExceptionCheck()) {
        LSPLANT_LOGE("event=java_exception where=%s", where);
        env->ExceptionDescribe();
        env->ExceptionClear();
    }
}


bool verifyModuleSigningCertificate(
        JNIEnv *env, jobject targetApplication, bool *retryablePackageVisibilityFailure) {
    if (retryablePackageVisibilityFailure != nullptr) {
        *retryablePackageVisibilityFailure = false;
    }
    constexpr char expectedFingerprint[] = REMINMINGUARD_EXPECTED_SIGNER_SHA256;
    if (env == nullptr || targetApplication == nullptr
            || sizeof(expectedFingerprint) != 65) {
        LSPLANT_LOGE("event=module_signature_rejected reason=trusted_fingerprint_unavailable");
        return false;
    }

    for (size_t i = 0; i < 64; ++i) {
        const char c = expectedFingerprint[i];
        if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
            LSPLANT_LOGE("event=module_signature_rejected reason=invalid_trusted_fingerprint");
            return false;
        }
    }

    jclass contextClass = nullptr;
    jobject packageManager = nullptr;
    jclass packageManagerClass = nullptr;
    jstring packageName = nullptr;
    jobject packageInfo = nullptr;
    jclass packageInfoClass = nullptr;
    jobject signingInfo = nullptr;
    jclass signingInfoClass = nullptr;
    jobjectArray signers = nullptr;
    jobject signature = nullptr;
    jclass signatureClass = nullptr;
    jbyteArray encodedCertificate = nullptr;
    jclass messageDigestClass = nullptr;
    jstring algorithm = nullptr;
    jobject messageDigest = nullptr;
    jbyteArray digest = nullptr;
    bool verified = false;

    do {
        contextClass = env->FindClass("android/content/Context");
        if (contextClass == nullptr) break;

        jmethodID getPackageManager = env->GetMethodID(
                contextClass, "getPackageManager",
                "()Landroid/content/pm/PackageManager;");
        if (getPackageManager == nullptr) break;

        packageManager = env->CallObjectMethod(targetApplication, getPackageManager);
        if (env->ExceptionCheck() || packageManager == nullptr) break;

        packageManagerClass = env->GetObjectClass(packageManager);
        if (packageManagerClass == nullptr) break;

        jmethodID getPackageInfo = env->GetMethodID(
                packageManagerClass, "getPackageInfo",
                "(Ljava/lang/String;I)Landroid/content/pm/PackageInfo;");
        if (getPackageInfo == nullptr) break;

        jint flags = 0x00000040; // PackageManager.GET_SIGNATURES (API 26-27 fallback)
        jclass versionClass = env->FindClass("android/os/Build$VERSION");
        if (versionClass != nullptr) {
            jfieldID sdkIntField = env->GetStaticFieldID(versionClass, "SDK_INT", "I");
            if (sdkIntField != nullptr
                    && env->GetStaticIntField(versionClass, sdkIntField) >= 28) {
                flags |= 0x08000000; // PackageManager.GET_SIGNING_CERTIFICATES
            }
            if (env->ExceptionCheck()) env->ExceptionClear();
            env->DeleteLocalRef(versionClass);
        } else if (env->ExceptionCheck()) {
            env->ExceptionClear();
        }

        packageName = env->NewStringUTF(kModulePackage);
        if (packageName == nullptr) break;

        packageInfo = env->CallObjectMethod(
                packageManager, getPackageInfo, packageName, flags);
        if (env->ExceptionCheck()) {
            // A URI grant makes the provider-owning module app visible to this
            // target on Android 11+. The manager's grant synchronization is
            // asynchronous, so retry only the expected not-visible-yet result.
            jthrowable lookupException = env->ExceptionOccurred();
            env->ExceptionClear();
            jclass nameNotFoundClass = env->FindClass(
                    "android/content/pm/PackageManager$NameNotFoundException");
            bool packageNotVisible = nameNotFoundClass != nullptr
                    && lookupException != nullptr
                    && env->IsInstanceOf(lookupException, nameNotFoundClass);
            if (env->ExceptionCheck()) env->ExceptionClear();
            if (nameNotFoundClass != nullptr) env->DeleteLocalRef(nameNotFoundClass);
            if (lookupException != nullptr) env->DeleteLocalRef(lookupException);

            if (packageNotVisible) {
                if (retryablePackageVisibilityFailure != nullptr) {
                    *retryablePackageVisibilityFailure = true;
                }
                LSPLANT_LOGW(
                        "event=module_signature_verification_retry reason=package_not_visible package=%s",
                        kModulePackage);
            } else {
                LSPLANT_LOGE(
                        "event=module_signature_rejected reason=package_info_lookup_failed package=%s",
                        kModulePackage);
            }
            break;
        }
        if (packageInfo == nullptr) {
            LSPLANT_LOGE(
                    "event=module_signature_rejected reason=package_info_unavailable package=%s",
                    kModulePackage);
            break;
        }

        packageInfoClass = env->GetObjectClass(packageInfo);
        if (packageInfoClass == nullptr) break;

        // API 28+: prefer the current APK content signer, not historical signers.
        jfieldID signingInfoField = env->GetFieldID(
                packageInfoClass, "signingInfo",
                "Landroid/content/pm/SigningInfo;");
        if (signingInfoField != nullptr) {
            signingInfo = env->GetObjectField(packageInfo, signingInfoField);
            if (env->ExceptionCheck()) {
                env->ExceptionClear();
                signingInfo = nullptr;
            }
        } else if (env->ExceptionCheck()) {
            env->ExceptionClear();
        }

        if (signingInfo != nullptr) {
            signingInfoClass = env->GetObjectClass(signingInfo);
            jmethodID getApkContentsSigners = signingInfoClass == nullptr ? nullptr
                    : env->GetMethodID(signingInfoClass, "getApkContentsSigners",
                            "()[Landroid/content/pm/Signature;");
            if (getApkContentsSigners != nullptr) {
                signers = reinterpret_cast<jobjectArray>(
                        env->CallObjectMethod(signingInfo, getApkContentsSigners));
                if (env->ExceptionCheck()) {
                    env->ExceptionClear();
                    signers = nullptr;
                }
            } else if (env->ExceptionCheck()) {
                env->ExceptionClear();
            }
        }

        // API 26-27 fallback, or defensive fallback if SigningInfo is unavailable.
        if (signers == nullptr) {
            jfieldID signaturesField = env->GetFieldID(
                    packageInfoClass, "signatures",
                    "[Landroid/content/pm/Signature;");
            if (signaturesField != nullptr) {
                signers = reinterpret_cast<jobjectArray>(
                        env->GetObjectField(packageInfo, signaturesField));
            }
            if (env->ExceptionCheck()) env->ExceptionClear();
        }

        if (signers == nullptr || env->GetArrayLength(signers) != 1) {
            LSPLANT_LOGE("event=module_signature_rejected reason=missing_or_multiple_signers");
            break;
        }

        signature = env->GetObjectArrayElement(signers, 0);
        if (signature == nullptr) break;

        signatureClass = env->GetObjectClass(signature);
        jmethodID toByteArray = signatureClass == nullptr ? nullptr
                : env->GetMethodID(signatureClass, "toByteArray", "()[B");
        if (toByteArray == nullptr) break;

        encodedCertificate = reinterpret_cast<jbyteArray>(
                env->CallObjectMethod(signature, toByteArray));
        if (env->ExceptionCheck() || encodedCertificate == nullptr) break;

        messageDigestClass = env->FindClass("java/security/MessageDigest");
        if (messageDigestClass == nullptr) break;
        jmethodID getInstance = env->GetStaticMethodID(
                messageDigestClass, "getInstance",
                "(Ljava/lang/String;)Ljava/security/MessageDigest;");
        if (getInstance == nullptr) break;

        algorithm = env->NewStringUTF("SHA-256");
        if (algorithm == nullptr) break;
        messageDigest = env->CallStaticObjectMethod(
                messageDigestClass, getInstance, algorithm);
        if (env->ExceptionCheck() || messageDigest == nullptr) break;

        jmethodID digestMethod = env->GetMethodID(
                messageDigestClass, "digest", "([B)[B");
        if (digestMethod == nullptr) break;
        digest = reinterpret_cast<jbyteArray>(
                env->CallObjectMethod(messageDigest, digestMethod, encodedCertificate));
        if (env->ExceptionCheck() || digest == nullptr || env->GetArrayLength(digest) != 32) {
            break;
        }

        jbyte digestBytes[32];
        env->GetByteArrayRegion(digest, 0, 32, digestBytes);
        if (env->ExceptionCheck()) break;

        static constexpr char kHex[] = "0123456789abcdef";
        char actualFingerprint[65];
        for (size_t i = 0; i < 32; ++i) {
            const unsigned char value = static_cast<unsigned char>(digestBytes[i]);
            actualFingerprint[i * 2] = kHex[(value >> 4) & 0x0f];
            actualFingerprint[i * 2 + 1] = kHex[value & 0x0f];
        }
        actualFingerprint[64] = '\0';

        verified = std::strcmp(actualFingerprint, expectedFingerprint) == 0;
        if (!verified) {
            LSPLANT_LOGE("event=module_signature_rejected reason=certificate_mismatch package=%s",
                    kModulePackage);
        } else {
            LSPLANT_LOGI("event=module_signature_verified package=%s", kModulePackage);
        }
    } while (false);

    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        verified = false;
    }

    if (digest != nullptr) env->DeleteLocalRef(digest);
    if (messageDigest != nullptr) env->DeleteLocalRef(messageDigest);
    if (algorithm != nullptr) env->DeleteLocalRef(algorithm);
    if (messageDigestClass != nullptr) env->DeleteLocalRef(messageDigestClass);
    if (encodedCertificate != nullptr) env->DeleteLocalRef(encodedCertificate);
    if (signatureClass != nullptr) env->DeleteLocalRef(signatureClass);
    if (signature != nullptr) env->DeleteLocalRef(signature);
    if (signers != nullptr) env->DeleteLocalRef(signers);
    if (signingInfoClass != nullptr) env->DeleteLocalRef(signingInfoClass);
    if (signingInfo != nullptr) env->DeleteLocalRef(signingInfo);
    if (packageInfoClass != nullptr) env->DeleteLocalRef(packageInfoClass);
    if (packageInfo != nullptr) env->DeleteLocalRef(packageInfo);
    if (packageName != nullptr) env->DeleteLocalRef(packageName);
    if (packageManagerClass != nullptr) env->DeleteLocalRef(packageManagerClass);
    if (packageManager != nullptr) env->DeleteLocalRef(packageManager);
    if (contextClass != nullptr) env->DeleteLocalRef(contextClass);

    return verified;
}

void setHookTestState(JNIEnv *env, jclass callbackClass, const char *state) {
    if (env == nullptr || callbackClass == nullptr || state == nullptr) return;
    jmethodID setter = env->GetStaticMethodID(
            callbackClass, "setState", "(Ljava/lang/String;)V");
    if (setter == nullptr) {
        clearException(env, "lookup_setState");
        return;
    }
    jstring value = env->NewStringUTF(state);
    if (value == nullptr) {
        clearException(env, "new_state_string");
        return;
    }
    env->CallStaticVoidMethod(callbackClass, setter, value);
    clearException(env, "call_setState");
    env->DeleteLocalRef(value);
}

jboolean JNICALL nativeRequestUnhook(JNIEnv *env, jclass /*callbackClass*/) {
    std::lock_guard<std::mutex> lock(g_hook_test_mutex);
    if (env == nullptr || g_hook_target_method == nullptr
            || g_hook_backup_method == nullptr || g_hook_callback_class == nullptr) {
        LSPLANT_LOGW("event=hook_test_unhook_result success=0 reason=not_installed");
        return JNI_FALSE;
    }

    const bool hooked = lsplant::IsHooked(env, g_hook_target_method);
    const bool success = hooked && lsplant::UnHook(env, g_hook_target_method);
    clearException(env, "unhook_target");
    setHookTestState(env, g_hook_callback_class, success ? "UNHOOKED" : "UNHOOK_FAILED");
    LSPLANT_LOGI("event=hook_test_unhook_result success=%d was_hooked=%d",
            success ? 1 : 0, hooked ? 1 : 0);

    if (success) {
        env->DeleteGlobalRef(g_hook_target_method);
        env->DeleteGlobalRef(g_hook_callback_object);
        env->DeleteGlobalRef(g_hook_callback_method);
        // LSPlant::UnHook() consumes and deletes the global backup reference
        // that Hook() returned (it is the same reference LSPlant stored).
        // Do not DeleteGlobalRef() here: that would delete the same JNI handle twice.
        g_hook_backup_method = nullptr;
        env->DeleteGlobalRef(g_hook_callback_class);
        g_hook_target_method = nullptr;
        g_hook_callback_object = nullptr;
        g_hook_callback_method = nullptr;
        g_hook_backup_method = nullptr;
        g_hook_callback_class = nullptr;
    }
    return success ? JNI_TRUE : JNI_FALSE;
}

jclass loadAppClass(JNIEnv *env, jobject classLoader, const char *className) {
    jclass loaderClass = env->FindClass("java/lang/ClassLoader");
    if (loaderClass == nullptr) {
        clearException(env, "find_ClassLoader");
        return nullptr;
    }
    jmethodID loadClass = env->GetMethodID(
            loaderClass, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
    if (loadClass == nullptr) {
        clearException(env, "lookup_ClassLoader_loadClass");
        env->DeleteLocalRef(loaderClass);
        return nullptr;
    }
    jstring name = env->NewStringUTF(className);
    if (name == nullptr) {
        clearException(env, "new_class_name");
        env->DeleteLocalRef(loaderClass);
        return nullptr;
    }
    jobject loaded = env->CallObjectMethod(classLoader, loadClass, name);
    clearException(env, "ClassLoader_loadClass");
    env->DeleteLocalRef(name);
    env->DeleteLocalRef(loaderClass);
    return reinterpret_cast<jclass>(loaded);
}

bool installHookTest(JNIEnv *env, jobject classLoader) {
    if (env == nullptr || classLoader == nullptr) return false;

    jclass targetClass = loadAppClass(env, classLoader, kHookTargetClass);
    if (targetClass == nullptr) {
        LSPLANT_LOGE("event=hook_test_install_result success=0 reason=target_class_not_found");
        return false;
    }
    jclass callbackClass = loadAppClass(env, classLoader, kHookCallbackClass);
    if (callbackClass == nullptr) {
        LSPLANT_LOGE("event=hook_test_install_result success=0 reason=callback_class_not_found");
        env->DeleteLocalRef(targetClass);
        return false;
    }

    jclass classClass = env->FindClass("java/lang/Class");
    jclass integerClass = env->FindClass("java/lang/Integer");
    jclass objectArrayClass = env->FindClass("[Ljava/lang/Object;");
    if (classClass == nullptr || integerClass == nullptr || objectArrayClass == nullptr) {
        clearException(env, "find_reflection_types");
        if (classClass) env->DeleteLocalRef(classClass);
        if (integerClass) env->DeleteLocalRef(integerClass);
        if (objectArrayClass) env->DeleteLocalRef(objectArrayClass);
        env->DeleteLocalRef(targetClass);
        env->DeleteLocalRef(callbackClass);
        return false;
    }

    jfieldID integerTypeField = env->GetStaticFieldID(integerClass, "TYPE", "Ljava/lang/Class;");
    jobject integerType = integerTypeField == nullptr
            ? nullptr : env->GetStaticObjectField(integerClass, integerTypeField);
    clearException(env, "get_primitive_int_class");

    jmethodID getDeclaredMethod = env->GetMethodID(
            classClass,
            "getDeclaredMethod",
            "(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;");
    jmethodID getConstructor = env->GetMethodID(
            callbackClass, "<init>", "()V");
    if (integerType == nullptr || getDeclaredMethod == nullptr || getConstructor == nullptr) {
        clearException(env, "lookup_test_reflection_methods");
        if (integerType) env->DeleteLocalRef(integerType);
        env->DeleteLocalRef(classClass);
        env->DeleteLocalRef(integerClass);
        env->DeleteLocalRef(objectArrayClass);
        env->DeleteLocalRef(targetClass);
        env->DeleteLocalRef(callbackClass);
        return false;
    }

    jstring targetName = env->NewStringUTF(kHookTargetMethod);
    jobjectArray targetParams = env->NewObjectArray(2, classClass, nullptr);
    if (targetParams != nullptr) {
        env->SetObjectArrayElement(targetParams, 0, integerType);
        env->SetObjectArrayElement(targetParams, 1, integerType);
    }
    jobject targetMethod = (targetName == nullptr || targetParams == nullptr)
            ? nullptr : env->CallObjectMethod(targetClass, getDeclaredMethod, targetName, targetParams);
    clearException(env, "resolve_target_method");

    jstring callbackName = env->NewStringUTF(kHookCallbackMethod);
    jobjectArray callbackParams = env->NewObjectArray(1, classClass, nullptr);
    if (callbackParams != nullptr) {
        env->SetObjectArrayElement(callbackParams, 0, objectArrayClass);
    }
    jobject callbackMethod = (callbackName == nullptr || callbackParams == nullptr)
            ? nullptr : env->CallObjectMethod(callbackClass, getDeclaredMethod, callbackName, callbackParams);
    clearException(env, "resolve_callback_method");

    jobject callbackObject = env->NewObject(callbackClass, getConstructor);
    clearException(env, "construct_callback_object");

    if (targetMethod == nullptr || callbackMethod == nullptr || callbackObject == nullptr) {
        LSPLANT_LOGE("event=hook_test_install_result success=0 reason=method_or_callback_lookup_failed");
        if (targetName) env->DeleteLocalRef(targetName);
        if (targetParams) env->DeleteLocalRef(targetParams);
        if (callbackName) env->DeleteLocalRef(callbackName);
        if (callbackParams) env->DeleteLocalRef(callbackParams);
        if (targetMethod) env->DeleteLocalRef(targetMethod);
        if (callbackMethod) env->DeleteLocalRef(callbackMethod);
        if (callbackObject) env->DeleteLocalRef(callbackObject);
        env->DeleteLocalRef(integerType);
        env->DeleteLocalRef(classClass);
        env->DeleteLocalRef(integerClass);
        env->DeleteLocalRef(objectArrayClass);
        env->DeleteLocalRef(targetClass);
        env->DeleteLocalRef(callbackClass);
        return false;
    }

    JNINativeMethod nativeMethods[] = {
            {const_cast<char *>("nativeRequestUnhook"), const_cast<char *>("()Z"),
             reinterpret_cast<void *>(nativeRequestUnhook)}
    };
    const jint registerStatus = env->RegisterNatives(callbackClass, nativeMethods, 1);
    clearException(env, "register_native_unhook");
    if (registerStatus != JNI_OK) {
        LSPLANT_LOGE("event=hook_test_install_result success=0 reason=register_native_failed status=%d",
                registerStatus);
        env->DeleteLocalRef(targetName);
        env->DeleteLocalRef(targetParams);
        env->DeleteLocalRef(callbackName);
        env->DeleteLocalRef(callbackParams);
        env->DeleteLocalRef(targetMethod);
        env->DeleteLocalRef(callbackMethod);
        env->DeleteLocalRef(callbackObject);
        env->DeleteLocalRef(integerType);
        env->DeleteLocalRef(classClass);
        env->DeleteLocalRef(integerClass);
        env->DeleteLocalRef(objectArrayClass);
        env->DeleteLocalRef(targetClass);
        env->DeleteLocalRef(callbackClass);
        return false;
    }

    jobject targetGlobal = env->NewGlobalRef(targetMethod);
    jobject callbackGlobal = env->NewGlobalRef(callbackObject);
    jobject callbackMethodGlobal = env->NewGlobalRef(callbackMethod);
    jclass callbackClassGlobal = reinterpret_cast<jclass>(env->NewGlobalRef(callbackClass));
    if (targetGlobal == nullptr || callbackGlobal == nullptr
            || callbackMethodGlobal == nullptr || callbackClassGlobal == nullptr) {
        clearException(env, "create_hook_global_refs");
        if (targetGlobal) env->DeleteGlobalRef(targetGlobal);
        if (callbackGlobal) env->DeleteGlobalRef(callbackGlobal);
        if (callbackMethodGlobal) env->DeleteGlobalRef(callbackMethodGlobal);
        if (callbackClassGlobal) env->DeleteGlobalRef(callbackClassGlobal);
        env->DeleteLocalRef(targetName);
        env->DeleteLocalRef(targetParams);
        env->DeleteLocalRef(callbackName);
        env->DeleteLocalRef(callbackParams);
        env->DeleteLocalRef(targetMethod);
        env->DeleteLocalRef(callbackMethod);
        env->DeleteLocalRef(callbackObject);
        env->DeleteLocalRef(integerType);
        env->DeleteLocalRef(classClass);
        env->DeleteLocalRef(integerClass);
        env->DeleteLocalRef(objectArrayClass);
        env->DeleteLocalRef(targetClass);
        env->DeleteLocalRef(callbackClass);
        return false;
    }

    bool hookInstalled = false;
    {
        std::lock_guard<std::mutex> lock(g_hook_test_mutex);
        if (g_hook_target_method != nullptr) {
            LSPLANT_LOGW("event=hook_test_install_skipped reason=already_installed");
            hookInstalled = true;
            env->DeleteGlobalRef(targetGlobal);
            env->DeleteGlobalRef(callbackGlobal);
            env->DeleteGlobalRef(callbackMethodGlobal);
            env->DeleteGlobalRef(callbackClassGlobal);
        } else {
            jobject backup = lsplant::Hook(env, targetMethod, callbackObject, callbackMethod);
            clearException(env, "lsplant_Hook");
            if (backup != nullptr) {
                g_hook_target_method = targetGlobal;
                g_hook_callback_object = callbackGlobal;
                g_hook_callback_method = callbackMethodGlobal;
                // LSPlant::Hook returns a GLOBAL reference. Retain it for the
                // lifetime of the hook and release it only after UnHook succeeds.
                g_hook_backup_method = backup;
                g_hook_callback_class = callbackClassGlobal;
                hookInstalled = true;
                LSPLANT_LOGI("event=hook_test_install_result success=1 target=%s.%s backup=1",
                        kHookTargetClass, kHookTargetMethod);
                setHookTestState(env, g_hook_callback_class, "HOOK_INSTALLED");
            } else {
                LSPLANT_LOGE("event=hook_test_install_result success=0 reason=lsplant_hook_returned_null");
                env->DeleteGlobalRef(targetGlobal);
                env->DeleteGlobalRef(callbackGlobal);
                env->DeleteGlobalRef(callbackMethodGlobal);
                env->DeleteGlobalRef(callbackClassGlobal);
            }
        }
    }

    if (targetName) env->DeleteLocalRef(targetName);
    if (targetParams) env->DeleteLocalRef(targetParams);
    if (callbackName) env->DeleteLocalRef(callbackName);
    if (callbackParams) env->DeleteLocalRef(callbackParams);
    env->DeleteLocalRef(targetMethod);
    env->DeleteLocalRef(callbackMethod);
    env->DeleteLocalRef(callbackObject);
    env->DeleteLocalRef(integerType);
    env->DeleteLocalRef(classClass);
    env->DeleteLocalRef(integerClass);
    env->DeleteLocalRef(objectArrayClass);
    env->DeleteLocalRef(targetClass);
    env->DeleteLocalRef(callbackClass);
    return hookInstalled;
}

void hookTestWorker(JavaVM *vm) {
    JNIEnv *env = nullptr;
    jint attachStatus = JNI_ERR;
#ifdef __ANDROID__
    if (vm != nullptr) attachStatus = vm->AttachCurrentThread(&env, nullptr);
#else
    if (vm != nullptr) attachStatus = vm->AttachCurrentThread(reinterpret_cast<void **>(&env), nullptr);
#endif
    if (attachStatus != JNI_OK || env == nullptr) {
        LSPLANT_LOGE("event=hook_test_worker_failed reason=attach_thread status=%d", attachStatus);
        return;
    }

    jclass activityThread = env->FindClass("android/app/ActivityThread");
    if (activityThread == nullptr) {
        clearException(env, "find_ActivityThread");
        LSPLANT_LOGE("event=hook_test_worker_failed reason=ActivityThread_not_found");
        vm->DetachCurrentThread();
        return;
    }
    jmethodID currentApplication = env->GetStaticMethodID(
            activityThread, "currentApplication", "()Landroid/app/Application;");
    if (currentApplication == nullptr) {
        clearException(env, "lookup_currentApplication");
        LSPLANT_LOGE("event=hook_test_worker_failed reason=currentApplication_not_found");
        env->DeleteLocalRef(activityThread);
        vm->DetachCurrentThread();
        return;
    }

    LSPLANT_LOGI("event=hook_test_waiting_for_application package=%s", kHookTestPackage);
    bool installed = false;
    for (int attempt = 0; attempt < 600 && !installed; ++attempt) {
        env->PushLocalFrame(24);
        jobject application = env->CallStaticObjectMethod(activityThread, currentApplication);
        if (env->ExceptionCheck()) {
            clearException(env, "poll_currentApplication");
        } else if (application != nullptr) {
            jclass applicationClass = env->GetObjectClass(application);
            jmethodID getClassLoader = applicationClass == nullptr ? nullptr
                    : env->GetMethodID(applicationClass, "getClassLoader", "()Ljava/lang/ClassLoader;");
            if (getClassLoader == nullptr) {
                clearException(env, "lookup_application_classLoader");
            } else {
                jobject classLoader = env->CallObjectMethod(application, getClassLoader);
                clearException(env, "get_application_classLoader");
                if (classLoader != nullptr) {
                    LSPLANT_LOGI("event=hook_test_application_ready attempt=%d", attempt + 1);
                    installed = installHookTest(env, classLoader);
                }
            }
        }
        env->PopLocalFrame(nullptr);
        if (!installed) std::this_thread::sleep_for(std::chrono::milliseconds(100));
    }

    if (!installed) {
        LSPLANT_LOGE("event=hook_test_install_result success=0 reason=application_or_test_classes_timeout");
    }
    env->DeleteLocalRef(activityThread);
    vm->DetachCurrentThread();
}


// The manager's Context.grantUriPermission() grant makes the provider-owning
// module app visible to the selected target on Android 11+. Persisting that
// already-granted URI permission is separate: it preserves access across
// reboots. Runtime installers must verify the module signer before calling
// this function so the target never persists the grant before verification.
bool g_settings_uri_grant_persisted = false;
bool g_settings_uri_grant_failure_logged = false;
std::mutex g_settings_uri_grant_mutex;

bool persistSettingsUriGrant(JNIEnv *env, jobject targetApplication, const char *packageName) {
    std::lock_guard<std::mutex> grantLock(g_settings_uri_grant_mutex);
    if (g_settings_uri_grant_persisted) return true;
    if (env == nullptr || targetApplication == nullptr || packageName == nullptr) return false;

    jclass contextClass = env->FindClass("android/content/Context");
    if (contextClass == nullptr) {
        clearException(env, "persist_uri_find_context");
        return false;
    }

    jmethodID getContentResolver = env->GetMethodID(
            contextClass, "getContentResolver", "()Landroid/content/ContentResolver;");
    jobject resolver = getContentResolver == nullptr
            ? nullptr : env->CallObjectMethod(targetApplication, getContentResolver);
    if (resolver == nullptr || env->ExceptionCheck()) {
        clearException(env, "persist_uri_get_content_resolver");
        if (resolver != nullptr) env->DeleteLocalRef(resolver);
        env->DeleteLocalRef(contextClass);
        return false;
    }

    jclass uriClass = env->FindClass("android/net/Uri");
    if (uriClass == nullptr) {
        clearException(env, "persist_uri_find_uri");
        env->DeleteLocalRef(resolver);
        env->DeleteLocalRef(contextClass);
        return false;
    }
    jmethodID parseUri = env->GetStaticMethodID(
            uriClass, "parse", "(Ljava/lang/String;)Landroid/net/Uri;");
    if (parseUri == nullptr) {
        clearException(env, "persist_uri_lookup_parse");
        env->DeleteLocalRef(uriClass);
        env->DeleteLocalRef(resolver);
        env->DeleteLocalRef(contextClass);
        return false;
    }
    std::string uriText = std::string("content://") + kModulePackage
            + ".settings/prefs/" + packageName;
    jstring uriString = env->NewStringUTF(uriText.c_str());
    jobject settingsUri = (parseUri == nullptr || uriString == nullptr) ? nullptr
            : env->CallStaticObjectMethod(uriClass, parseUri, uriString);
    if (settingsUri == nullptr || env->ExceptionCheck()) {
        clearException(env, "persist_uri_parse_settings_uri");
        if (settingsUri != nullptr) env->DeleteLocalRef(settingsUri);
        if (uriString != nullptr) env->DeleteLocalRef(uriString);
        if (uriClass != nullptr) env->DeleteLocalRef(uriClass);
        env->DeleteLocalRef(resolver);
        env->DeleteLocalRef(contextClass);
        return false;
    }

    jclass resolverClass = env->FindClass("android/content/ContentResolver");
    jmethodID takePersistablePermission = resolverClass == nullptr ? nullptr
            : env->GetMethodID(
                    resolverClass, "takePersistableUriPermission",
                    "(Landroid/net/Uri;I)V");
    if (takePersistablePermission == nullptr) {
        clearException(env, "persist_uri_lookup_take_permission");
        if (resolverClass != nullptr) env->DeleteLocalRef(resolverClass);
        env->DeleteLocalRef(settingsUri);
        env->DeleteLocalRef(uriString);
        env->DeleteLocalRef(uriClass);
        env->DeleteLocalRef(resolver);
        env->DeleteLocalRef(contextClass);
        return false;
    }

    // Intent.FLAG_GRANT_READ_URI_PERMISSION. PERSISTABLE is an offer flag on
    // the provider side, not a mode flag passed to takePersistableUriPermission.
    constexpr jint kReadUriPermission = 0x00000001;
    env->CallVoidMethod(resolver, takePersistablePermission, settingsUri, kReadUriPermission);
    const bool failed = env->ExceptionCheck();
    if (failed) {
        clearException(env, "persist_uri_take_permission");
        if (!g_settings_uri_grant_failure_logged) {
            LSPLANT_LOGW(
                    "event=settings_uri_persist_result success=0 package=%s reason=grant_not_offered_or_denied",
                    packageName);
            g_settings_uri_grant_failure_logged = true;
        }
    } else {
        g_settings_uri_grant_persisted = true;
        LSPLANT_LOGI(
                "event=settings_uri_persist_result success=1 package=%s", packageName);
    }

    env->DeleteLocalRef(resolverClass);
    env->DeleteLocalRef(settingsUri);
    env->DeleteLocalRef(uriString);
    env->DeleteLocalRef(uriClass);
    env->DeleteLocalRef(resolver);
    env->DeleteLocalRef(contextClass);
    return !failed;
}

bool installWebViewOverload(
        JNIEnv *env,
        jclass bridgeClass,
        jobject bridgeObject,
        jclass classClass,
        jclass objectArrayClass,
        jclass webViewClass,
        const char *targetMethodName,
        std::initializer_list<jclass> targetParameterTypes,
        const char *callbackMethodName,
        const char *backupSetterName,
        const char *displaySignature) {
    if (env == nullptr || bridgeClass == nullptr || bridgeObject == nullptr
            || classClass == nullptr || objectArrayClass == nullptr
            || webViewClass == nullptr || targetMethodName == nullptr
            || callbackMethodName == nullptr || backupSetterName == nullptr) {
        return false;
    }

    jmethodID getDeclaredMethod = env->GetMethodID(
            classClass,
            "getDeclaredMethod",
            "(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;");
    if (getDeclaredMethod == nullptr) {
        clearException(env, "url_lookup_getDeclaredMethod");
        return false;
    }

    // Resolve the LSPlant callback method: Object callback(Object[] args).
    jobjectArray callbackParams = env->NewObjectArray(1, classClass, nullptr);
    if (callbackParams != nullptr) {
        env->SetObjectArrayElement(callbackParams, 0, objectArrayClass);
    }
    jstring callbackName = env->NewStringUTF(callbackMethodName);
    jobject callbackMethod = (callbackParams == nullptr || callbackName == nullptr)
            ? nullptr
            : env->CallObjectMethod(bridgeClass, getDeclaredMethod, callbackName, callbackParams);
    clearException(env, "url_get_callback_reflection");

    // Resolve the exact WebView overload using its parameter Class objects.
    jobjectArray targetParams = env->NewObjectArray(
            static_cast<jsize>(targetParameterTypes.size()), classClass, nullptr);
    if (targetParams != nullptr) {
        jsize index = 0;
        for (jclass parameterType : targetParameterTypes) {
            env->SetObjectArrayElement(targetParams, index++, parameterType);
        }
    }
    jstring targetName = env->NewStringUTF(targetMethodName);
    jobject targetMethod = (targetParams == nullptr || targetName == nullptr)
            ? nullptr
            : env->CallObjectMethod(webViewClass, getDeclaredMethod, targetName, targetParams);
    clearException(env, "url_get_target_reflection");

    jmethodID setBackup = env->GetMethodID(
            bridgeClass, backupSetterName, "(Ljava/lang/reflect/Method;)V");
    if (setBackup == nullptr) clearException(env, "url_lookup_backup_setter");

    if (callbackParams != nullptr) env->DeleteLocalRef(callbackParams);
    if (callbackName != nullptr) env->DeleteLocalRef(callbackName);
    if (targetParams != nullptr) env->DeleteLocalRef(targetParams);
    if (targetName != nullptr) env->DeleteLocalRef(targetName);

    if (callbackMethod == nullptr || targetMethod == nullptr || setBackup == nullptr) {
        if (callbackMethod != nullptr) env->DeleteLocalRef(callbackMethod);
        if (targetMethod != nullptr) env->DeleteLocalRef(targetMethod);
        LSPLANT_LOGE("event=url_filter_overload_resolve_failed method=%s signature=%s",
                targetMethodName, displaySignature == nullptr ? "<unknown>" : displaySignature);
        return false;
    }

    // Avoid registering duplicate callbacks if a retry follows a partial install.
    for (const UrlHookReferences &existing : g_url_filter_hook_references) {
        if (existing.target_method != nullptr
                && env->IsSameObject(existing.target_method, targetMethod) == JNI_TRUE) {
            env->DeleteLocalRef(callbackMethod);
            env->DeleteLocalRef(targetMethod);
            return true;
        }
    }

    UrlHookReferences references;
    references.target_method = env->NewGlobalRef(targetMethod);
    references.callback_object = env->NewGlobalRef(bridgeObject);
    references.callback_method = env->NewGlobalRef(callbackMethod);
    references.callback_class = reinterpret_cast<jclass>(env->NewGlobalRef(bridgeClass));
    if (references.target_method == nullptr || references.callback_object == nullptr
            || references.callback_method == nullptr || references.callback_class == nullptr) {
        clearException(env, "url_create_overload_global_refs");
        if (references.target_method) env->DeleteGlobalRef(references.target_method);
        if (references.callback_object) env->DeleteGlobalRef(references.callback_object);
        if (references.callback_method) env->DeleteGlobalRef(references.callback_method);
        if (references.callback_class) env->DeleteGlobalRef(references.callback_class);
        env->DeleteLocalRef(callbackMethod);
        env->DeleteLocalRef(targetMethod);
        return false;
    }

    jobject backup = lsplant::Hook(env, targetMethod, bridgeObject, callbackMethod);
    clearException(env, "url_lsplant_Hook");
    if (backup == nullptr) {
        env->DeleteGlobalRef(references.target_method);
        env->DeleteGlobalRef(references.callback_object);
        env->DeleteGlobalRef(references.callback_method);
        env->DeleteGlobalRef(references.callback_class);
        env->DeleteLocalRef(callbackMethod);
        env->DeleteLocalRef(targetMethod);
        LSPLANT_LOGE("event=url_filter_overload_hook_failed method=%s signature=%s",
                targetMethodName, displaySignature == nullptr ? "<unknown>" : displaySignature);
        return false;
    }

    references.backup_method = backup; // LSPlant owns and later consumes this reference.
    g_url_filter_hook_references.push_back(references);
    env->CallVoidMethod(bridgeObject, setBackup, backup);
    clearException(env, "url_set_overload_backup");

    LSPLANT_LOGI("event=url_filter_overload_installed method=%s signature=%s",
            targetMethodName, displaySignature == nullptr ? "<unknown>" : displaySignature);
    env->DeleteLocalRef(callbackMethod);
    env->DeleteLocalRef(targetMethod);
    return true;
}

bool installWebViewUrlHook(
        JNIEnv *env,
        jobject targetApplication,
        const char *packageName,
        bool urlFilterEnabled,
        bool *retryableContextFailure) {
    if (retryableContextFailure != nullptr) *retryableContextFailure = false;
    if (env == nullptr || targetApplication == nullptr || packageName == nullptr) return false;

    jclass contextClass = env->FindClass("android/content/Context");
    if (contextClass == nullptr) {
        clearException(env, "url_find_Context");
        LSPLANT_LOGE("event=url_filter_install_result success=0 reason=context_class_missing");
        return false;
    }

    jmethodID createPackageContext = env->GetMethodID(
            contextClass,
            "createPackageContext",
            "(Ljava/lang/String;I)Landroid/content/Context;");
    jmethodID getTargetClassLoader = env->GetMethodID(
            contextClass, "getClassLoader", "()Ljava/lang/ClassLoader;");
    if (createPackageContext == nullptr || getTargetClassLoader == nullptr) {
        clearException(env, "url_lookup_createPackageContext");
        env->DeleteLocalRef(contextClass);
        LSPLANT_LOGE("event=url_filter_install_result success=0 reason=context_api_missing");
        return false;
    }

    jobject targetClassLoader = env->CallObjectMethod(targetApplication, getTargetClassLoader);
    clearException(env, "url_get_target_classloader");
    if (targetClassLoader == nullptr) {
        env->DeleteLocalRef(contextClass);
        LSPLANT_LOGE("event=url_filter_install_result success=0 reason=target_classloader_missing");
        return false;
    }

    if (!verifyModuleSigningCertificate(env, targetApplication, retryableContextFailure)) {
        LSPLANT_LOGE("event=url_filter_install_result success=0 reason=module_signature_verification_failed");
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(contextClass);
        return false;
    }
    if (!persistSettingsUriGrant(env, targetApplication, packageName)) {
        if (retryableContextFailure != nullptr) *retryableContextFailure = true;
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(contextClass);
        return false;
    }
    jstring modulePackage = env->NewStringUTF(kModulePackage);
    if (modulePackage == nullptr) {
        clearException(env, "url_new_module_package");
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(contextClass);
        return false;
    }

    constexpr jint kIncludeCodeAndIgnoreSecurity = 0x00000001 | 0x00000002;
    jobject moduleContext = env->CallObjectMethod(
            targetApplication, createPackageContext, modulePackage,
            kIncludeCodeAndIgnoreSecurity);
    env->DeleteLocalRef(modulePackage);
    const bool moduleContextException = env->ExceptionCheck();
    if (moduleContextException) env->ExceptionClear();
    env->DeleteLocalRef(contextClass);
    if (moduleContext == nullptr) {
        if (retryableContextFailure != nullptr) *retryableContextFailure = true;
        env->DeleteLocalRef(targetClassLoader);
        return false;
    }

    jclass moduleContextClass = env->GetObjectClass(moduleContext);
    jmethodID getClassLoader = moduleContextClass == nullptr ? nullptr
            : env->GetMethodID(moduleContextClass, "getClassLoader", "()Ljava/lang/ClassLoader;");
    jobject moduleClassLoader = getClassLoader == nullptr
            ? nullptr : env->CallObjectMethod(moduleContext, getClassLoader);
    clearException(env, "url_get_module_classloader");
    if (moduleContextClass != nullptr) env->DeleteLocalRef(moduleContextClass);
    if (moduleClassLoader == nullptr) {
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        LSPLANT_LOGE("event=url_filter_install_result success=0 reason=module_classloader_missing");
        return false;
    }

    jclass bridgeClass = loadAppClass(env, moduleClassLoader, kUrlBridgeClass);
    env->DeleteLocalRef(moduleClassLoader);
    if (bridgeClass == nullptr) {
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        LSPLANT_LOGE("event=url_filter_install_result success=0 reason=bridge_class_missing");
        return false;
    }

    jmethodID bridgeConstructor = env->GetMethodID(
            bridgeClass, "<init>",
            "(Landroid/content/Context;Ljava/lang/String;Ljava/lang/ClassLoader;Z)V");
    jmethodID isReady = env->GetMethodID(bridgeClass, "isReady", "()Z");
    jmethodID isUrlFilteringActive = env->GetMethodID(
            bridgeClass, "isUrlFilteringActive", "()Z");
    jmethodID hasOgAdViewClass = env->GetMethodID(
            bridgeClass, "hasOgAdViewClass", "()Z");
    if (bridgeConstructor == nullptr || isReady == nullptr
            || isUrlFilteringActive == nullptr || hasOgAdViewClass == nullptr) {
        clearException(env, "url_lookup_bridge_methods");
        env->DeleteLocalRef(bridgeClass);
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        LSPLANT_LOGE("event=url_filter_install_result success=0 reason=bridge_api_missing");
        return false;
    }

    jstring targetPackage = env->NewStringUTF(packageName);
    jobject bridgeObject = targetPackage == nullptr
            ? nullptr : env->NewObject(bridgeClass, bridgeConstructor,
                    moduleContext, targetPackage, targetClassLoader,
                    urlFilterEnabled ? JNI_TRUE : JNI_FALSE);
    if (targetPackage != nullptr) env->DeleteLocalRef(targetPackage);
    clearException(env, "url_construct_bridge");
    env->DeleteLocalRef(targetClassLoader);
    env->DeleteLocalRef(moduleContext);
    if (bridgeObject == nullptr) {
        env->DeleteLocalRef(bridgeClass);
        LSPLANT_LOGE("event=url_filter_install_result success=0 reason=bridge_construction_failed");
        return false;
    }

    const jboolean ready = env->CallBooleanMethod(bridgeObject, isReady);
    const jboolean urlActive = env->CallBooleanMethod(bridgeObject, isUrlFilteringActive);
    const jboolean ogAdViewAvailable = env->CallBooleanMethod(bridgeObject, hasOgAdViewClass);
    clearException(env, "url_bridge_isReady");
    if (ready != JNI_TRUE || (urlActive != JNI_TRUE && ogAdViewAvailable != JNI_TRUE)) {
        env->DeleteLocalRef(bridgeObject);
        env->DeleteLocalRef(bridgeClass);
        LSPLANT_LOGI("event=webview_hook_skipped package=%s reason=no_url_or_og_rule", packageName);
        // This is an expected no-op for selected apps that have neither URL
        // filtering enabled nor the Og AdWebView class.
        return true;
    }

    jclass classClass = env->FindClass("java/lang/Class");
    jclass objectArrayClass = env->FindClass("[Ljava/lang/Object;");
    jclass webViewClass = env->FindClass("android/webkit/WebView");
    jclass stringClass = env->FindClass("java/lang/String");
    jclass mapClass = env->FindClass("java/util/Map");
    if (classClass == nullptr || objectArrayClass == nullptr || webViewClass == nullptr
            || stringClass == nullptr || mapClass == nullptr) {
        clearException(env, "url_find_reflection_types");
        if (classClass) env->DeleteLocalRef(classClass);
        if (objectArrayClass) env->DeleteLocalRef(objectArrayClass);
        if (webViewClass) env->DeleteLocalRef(webViewClass);
        if (stringClass) env->DeleteLocalRef(stringClass);
        if (mapClass) env->DeleteLocalRef(mapClass);
        env->DeleteLocalRef(bridgeObject);
        env->DeleteLocalRef(bridgeClass);
        return false;
    }

    int installedCount = 0;
    const int expectedCount = ((ogAdViewAvailable == JNI_TRUE || urlActive == JNI_TRUE) ? 2 : 0)
            + (urlActive == JNI_TRUE ? 2 : 0);
    {
        std::lock_guard<std::mutex> lock(g_url_filter_mutex);
        // One shared pair of loadUrl hooks supports both Og's receiver-specific
        // rule and optional URL matching. Never install a second hook for Og.
        if (ogAdViewAvailable == JNI_TRUE || urlActive == JNI_TRUE) {
            if (installWebViewOverload(env, bridgeClass, bridgeObject, classClass,
                    objectArrayClass, webViewClass, "loadUrl", {stringClass},
                    "onWebViewLoadUrl", "setBackup", "loadUrl(String)")) {
                ++installedCount;
            }
            if (installWebViewOverload(env, bridgeClass, bridgeObject, classClass,
                    objectArrayClass, webViewClass, "loadUrl", {stringClass, mapClass},
                    "onWebViewLoadUrlWithHeaders", "setBackupLoadUrlWithHeaders",
                    "loadUrl(String,Map)")) {
                ++installedCount;
            }
        }
        if (urlActive == JNI_TRUE) {
            if (installWebViewOverload(env, bridgeClass, bridgeObject, classClass,
                    objectArrayClass, webViewClass, "loadData", {stringClass, stringClass, stringClass},
                    "onWebViewLoadData", "setBackupLoadData", "loadData(String,String,String)")) {
                ++installedCount;
            }
            if (installWebViewOverload(env, bridgeClass, bridgeObject, classClass,
                    objectArrayClass, webViewClass, "loadDataWithBaseURL",
                    {stringClass, stringClass, stringClass, stringClass, stringClass},
                    "onWebViewLoadDataWithBaseUrl", "setBackupLoadDataWithBaseUrl",
                    "loadDataWithBaseURL(String,String,String,String,String)")) {
                ++installedCount;
            }
        }
    }

    env->DeleteLocalRef(classClass);
    env->DeleteLocalRef(objectArrayClass);
    env->DeleteLocalRef(webViewClass);
    env->DeleteLocalRef(stringClass);
    env->DeleteLocalRef(mapClass);
    env->DeleteLocalRef(bridgeObject);
    env->DeleteLocalRef(bridgeClass);

    LSPLANT_LOGI("event=webview_hook_install_summary package=%s installed=%d expected=%d url_filter=%d og_adview=%d",
            packageName, installedCount, expectedCount,
            urlActive == JNI_TRUE ? 1 : 0, ogAdViewAvailable == JNI_TRUE ? 1 : 0);
    if (expectedCount > 0 && installedCount == expectedCount) {
        LSPLANT_LOGI("event=webview_hook_install_result success=1 package=%s methods=%d",
                packageName, installedCount);
        return true;
    }
    LSPLANT_LOGE("event=webview_hook_install_result success=0 reason=partial_install package=%s installed=%d expected=%d",
            packageName, installedCount, expectedCount);
    return false;
}

void webViewUrlFilterWorker(JavaVM *vm, const std::string packageName, bool urlFilterEnabled) {
    JNIEnv *env = nullptr;
    jint attachStatus = JNI_ERR;
#ifdef __ANDROID__
    if (vm != nullptr) attachStatus = vm->AttachCurrentThread(&env, nullptr);
#else
    if (vm != nullptr) attachStatus = vm->AttachCurrentThread(reinterpret_cast<void **>(&env), nullptr);
#endif
    if (attachStatus != JNI_OK || env == nullptr) {
        LSPLANT_LOGE("event=url_filter_worker_failed reason=attach_thread status=%d", attachStatus);
        return;
    }

    jclass activityThread = env->FindClass("android/app/ActivityThread");
    if (activityThread == nullptr) {
        clearException(env, "url_find_ActivityThread");
        LSPLANT_LOGE("event=url_filter_worker_failed reason=ActivityThread_not_found");
        vm->DetachCurrentThread();
        return;
    }
    jmethodID currentApplication = env->GetStaticMethodID(
            activityThread, "currentApplication", "()Landroid/app/Application;");
    if (currentApplication == nullptr) {
        clearException(env, "url_lookup_currentApplication");
        env->DeleteLocalRef(activityThread);
        vm->DetachCurrentThread();
        return;
    }

    bool installed = false;
    int contextRetryCount = 0;
    bool contextRetryTimedOut = false;
    constexpr int kMaxContextRetries = 120;  // Up to 30 seconds while boot grants settle.
    LSPLANT_LOGI("event=url_filter_waiting_for_application package=%s", packageName.c_str());
    for (int attempt = 0; attempt < 600 && !installed; ++attempt) {
        env->PushLocalFrame(32);
        jobject application = env->CallStaticObjectMethod(activityThread, currentApplication);
        if (env->ExceptionCheck()) {
            clearException(env, "url_poll_currentApplication");
        } else if (application != nullptr) {
            bool retryableContextFailure = false;
            installed = installWebViewUrlHook(
                    env, application, packageName.c_str(), urlFilterEnabled,
                    &retryableContextFailure);
            if (!installed) {
                if (retryableContextFailure && contextRetryCount < kMaxContextRetries) {
                    ++contextRetryCount;
                    if (contextRetryCount == 1 || contextRetryCount % 10 == 0) {
                        LSPLANT_LOGW(
                                "event=url_filter_context_retry package=%s retry=%d",
                                packageName.c_str(), contextRetryCount);
                    }
                    env->PopLocalFrame(nullptr);
                    std::this_thread::sleep_for(std::chrono::milliseconds(250));
                    continue;
                }

                contextRetryTimedOut = retryableContextFailure;
                LSPLANT_LOGE(
                        "event=url_filter_install_result success=0 reason=%s package=%s attempt=%d",
                        contextRetryTimedOut ? "module_context_retry_timeout" : "install_failed",
                        packageName.c_str(), attempt + 1);
                env->PopLocalFrame(nullptr);
                break;
            }
        }
        env->PopLocalFrame(nullptr);
        if (!installed) std::this_thread::sleep_for(std::chrono::milliseconds(100));
    }

    if (!installed && !contextRetryTimedOut) {
        LSPLANT_LOGE("event=url_filter_install_result success=0 reason=application_timeout package=%s",
                packageName.c_str());
    }
    env->DeleteLocalRef(activityThread);
    vm->DetachCurrentThread();
}


bool installActivityCreateHook(
        JNIEnv *env,
        jclass bridgeClass,
        jobject bridgeObject,
        jclass classClass,
        jclass objectArrayClass,
        jclass activityClass,
        jclass bundleClass) {
    if (env == nullptr || bridgeClass == nullptr || bridgeObject == nullptr
            || classClass == nullptr || objectArrayClass == nullptr
            || activityClass == nullptr || bundleClass == nullptr) {
        return false;
    }

    jmethodID getDeclaredMethod = env->GetMethodID(
            classClass,
            "getDeclaredMethod",
            "(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;");
    if (getDeclaredMethod == nullptr) {
        clearException(env, "activity_lookup_getDeclaredMethod");
        return false;
    }

    jobjectArray callbackParams = env->NewObjectArray(1, classClass, nullptr);
    if (callbackParams != nullptr) {
        env->SetObjectArrayElement(callbackParams, 0, objectArrayClass);
    }
    jstring callbackName = env->NewStringUTF("onActivityCreate");
    jobject callbackMethod = (callbackParams == nullptr || callbackName == nullptr)
            ? nullptr
            : env->CallObjectMethod(bridgeClass, getDeclaredMethod, callbackName, callbackParams);
    clearException(env, "activity_resolve_callback_method");

    jobjectArray targetParams = env->NewObjectArray(1, classClass, nullptr);
    if (targetParams != nullptr) {
        env->SetObjectArrayElement(targetParams, 0, bundleClass);
    }
    jstring targetName = env->NewStringUTF("onCreate");
    jobject targetMethod = (targetParams == nullptr || targetName == nullptr)
            ? nullptr
            : env->CallObjectMethod(activityClass, getDeclaredMethod, targetName, targetParams);
    clearException(env, "activity_resolve_target_method");

    jmethodID setBackup = env->GetMethodID(
            bridgeClass, "setBackupOnCreate", "(Ljava/lang/reflect/Method;)V");
    if (setBackup == nullptr) clearException(env, "activity_lookup_backup_setter");

    if (callbackParams != nullptr) env->DeleteLocalRef(callbackParams);
    if (callbackName != nullptr) env->DeleteLocalRef(callbackName);
    if (targetParams != nullptr) env->DeleteLocalRef(targetParams);
    if (targetName != nullptr) env->DeleteLocalRef(targetName);

    if (callbackMethod == nullptr || targetMethod == nullptr || setBackup == nullptr) {
        if (callbackMethod != nullptr) env->DeleteLocalRef(callbackMethod);
        if (targetMethod != nullptr) env->DeleteLocalRef(targetMethod);
        LSPLANT_LOGE("event=activity_hook_resolve_failed target=android.app.Activity.onCreate(Bundle)");
        return false;
    }

    {
        std::lock_guard<std::mutex> lock(g_activity_blocking_mutex);
        for (const ActivityHookReferences &existing : g_activity_hook_references) {
            if (existing.target_method != nullptr
                    && env->IsSameObject(existing.target_method, targetMethod) == JNI_TRUE) {
                env->DeleteLocalRef(callbackMethod);
                env->DeleteLocalRef(targetMethod);
                LSPLANT_LOGI("event=activity_hook_already_installed target=android.app.Activity.onCreate(Bundle)");
                return true;
            }
        }
    }

    ActivityHookReferences references;
    references.target_method = env->NewGlobalRef(targetMethod);
    references.callback_object = env->NewGlobalRef(bridgeObject);
    references.callback_method = env->NewGlobalRef(callbackMethod);
    references.callback_class = reinterpret_cast<jclass>(env->NewGlobalRef(bridgeClass));
    if (references.target_method == nullptr || references.callback_object == nullptr
            || references.callback_method == nullptr || references.callback_class == nullptr) {
        clearException(env, "activity_create_global_refs");
        if (references.target_method) env->DeleteGlobalRef(references.target_method);
        if (references.callback_object) env->DeleteGlobalRef(references.callback_object);
        if (references.callback_method) env->DeleteGlobalRef(references.callback_method);
        if (references.callback_class) env->DeleteGlobalRef(references.callback_class);
        env->DeleteLocalRef(callbackMethod);
        env->DeleteLocalRef(targetMethod);
        return false;
    }

    jobject backup = lsplant::Hook(env, targetMethod, bridgeObject, callbackMethod);
    clearException(env, "activity_lsplant_Hook");
    if (backup == nullptr) {
        env->DeleteGlobalRef(references.target_method);
        env->DeleteGlobalRef(references.callback_object);
        env->DeleteGlobalRef(references.callback_method);
        env->DeleteGlobalRef(references.callback_class);
        env->DeleteLocalRef(callbackMethod);
        env->DeleteLocalRef(targetMethod);
        LSPLANT_LOGE("event=activity_hook_install_result success=0 reason=lsplant_hook_failed");
        return false;
    }

    references.backup_method = backup; // LSPlant owns and later consumes this reference.
    {
        std::lock_guard<std::mutex> lock(g_activity_blocking_mutex);
        g_activity_hook_references.push_back(references);
    }
    env->CallVoidMethod(bridgeObject, setBackup, backup);
    clearException(env, "activity_set_backup");

    LSPLANT_LOGI("event=activity_hook_installed target=android.app.Activity.onCreate(Bundle)");
    env->DeleteLocalRef(callbackMethod);
    env->DeleteLocalRef(targetMethod);
    return true;
}

bool installActivityBlockingHook(
        JNIEnv *env,
        jobject targetApplication,
        const char *packageName,
        bool *retryableContextFailure) {
    if (retryableContextFailure != nullptr) *retryableContextFailure = false;
    if (env == nullptr || targetApplication == nullptr || packageName == nullptr) return false;

    jclass contextClass = env->FindClass("android/content/Context");
    if (contextClass == nullptr) {
        clearException(env, "activity_find_Context");
        return false;
    }
    jmethodID createPackageContext = env->GetMethodID(
            contextClass,
            "createPackageContext",
            "(Ljava/lang/String;I)Landroid/content/Context;");
    if (createPackageContext == nullptr) {
        clearException(env, "activity_lookup_createPackageContext");
        env->DeleteLocalRef(contextClass);
        return false;
    }

    if (!verifyModuleSigningCertificate(env, targetApplication, retryableContextFailure)) {
        LSPLANT_LOGE("event=activity_hook_install_result success=0 reason=module_signature_verification_failed");
        env->DeleteLocalRef(contextClass);
        return false;
    }
    if (!persistSettingsUriGrant(env, targetApplication, packageName)) {
        if (retryableContextFailure != nullptr) *retryableContextFailure = true;
        env->DeleteLocalRef(contextClass);
        return false;
    }
    jstring modulePackage = env->NewStringUTF(kModulePackage);
    constexpr jint kIncludeCodeAndIgnoreSecurity = 0x00000001 | 0x00000002;
    jobject moduleContext = modulePackage == nullptr
            ? nullptr : env->CallObjectMethod(
                    targetApplication, createPackageContext, modulePackage,
                    kIncludeCodeAndIgnoreSecurity);
    if (modulePackage != nullptr) env->DeleteLocalRef(modulePackage);
    const bool moduleContextException = env->ExceptionCheck();
    if (moduleContextException) env->ExceptionClear();
    env->DeleteLocalRef(contextClass);
    if (moduleContext == nullptr) {
        if (retryableContextFailure != nullptr) *retryableContextFailure = true;
        return false;
    }

    jclass moduleContextClass = env->GetObjectClass(moduleContext);
    jmethodID getClassLoader = moduleContextClass == nullptr ? nullptr
            : env->GetMethodID(
                    moduleContextClass, "getClassLoader", "()Ljava/lang/ClassLoader;");
    jobject moduleClassLoader = getClassLoader == nullptr
            ? nullptr : env->CallObjectMethod(moduleContext, getClassLoader);
    clearException(env, "activity_get_module_classloader");
    if (moduleContextClass != nullptr) env->DeleteLocalRef(moduleContextClass);
    if (moduleClassLoader == nullptr) {
        env->DeleteLocalRef(moduleContext);
        LSPLANT_LOGE("event=activity_hook_install_result success=0 reason=module_classloader_missing");
        return false;
    }

    jclass bridgeClass = loadAppClass(env, moduleClassLoader, kActivityBlockingBridgeClass);
    env->DeleteLocalRef(moduleClassLoader);
    if (bridgeClass == nullptr) {
        env->DeleteLocalRef(moduleContext);
        LSPLANT_LOGE("event=activity_hook_install_result success=0 reason=bridge_class_missing");
        return false;
    }

    jmethodID constructor = env->GetMethodID(
            bridgeClass, "<init>",
            "(Landroid/content/Context;Ljava/lang/String;)V");
    jmethodID isReady = env->GetMethodID(bridgeClass, "isReady", "()Z");
    if (constructor == nullptr || isReady == nullptr) {
        clearException(env, "activity_lookup_bridge_methods");
        env->DeleteLocalRef(bridgeClass);
        env->DeleteLocalRef(moduleContext);
        LSPLANT_LOGE("event=activity_hook_install_result success=0 reason=bridge_api_missing");
        return false;
    }

    jstring targetPackage = env->NewStringUTF(packageName);
    jobject bridgeObject = targetPackage == nullptr ? nullptr
            : env->NewObject(
                    bridgeClass, constructor, targetApplication, targetPackage);
    if (targetPackage != nullptr) env->DeleteLocalRef(targetPackage);
    clearException(env, "activity_construct_bridge");
    env->DeleteLocalRef(moduleContext);
    if (bridgeObject == nullptr) {
        env->DeleteLocalRef(bridgeClass);
        LSPLANT_LOGE("event=activity_hook_install_result success=0 reason=bridge_construction_failed");
        return false;
    }

    const jboolean ready = env->CallBooleanMethod(bridgeObject, isReady);
    clearException(env, "activity_bridge_isReady");
    if (ready != JNI_TRUE) {
        env->DeleteLocalRef(bridgeObject);
        env->DeleteLocalRef(bridgeClass);
        LSPLANT_LOGE("event=activity_hook_install_result success=0 reason=bridge_not_ready");
        return false;
    }

    jclass classClass = env->FindClass("java/lang/Class");
    jclass objectArrayClass = env->FindClass("[Ljava/lang/Object;");
    jclass activityClass = env->FindClass("android/app/Activity");
    jclass bundleClass = env->FindClass("android/os/Bundle");
    if (classClass == nullptr || objectArrayClass == nullptr
            || activityClass == nullptr || bundleClass == nullptr) {
        clearException(env, "activity_find_reflection_types");
        if (classClass) env->DeleteLocalRef(classClass);
        if (objectArrayClass) env->DeleteLocalRef(objectArrayClass);
        if (activityClass) env->DeleteLocalRef(activityClass);
        if (bundleClass) env->DeleteLocalRef(bundleClass);
        env->DeleteLocalRef(bridgeObject);
        env->DeleteLocalRef(bridgeClass);
        return false;
    }

    const bool installed = installActivityCreateHook(
            env, bridgeClass, bridgeObject, classClass,
            objectArrayClass, activityClass, bundleClass);
    env->DeleteLocalRef(classClass);
    env->DeleteLocalRef(objectArrayClass);
    env->DeleteLocalRef(activityClass);
    env->DeleteLocalRef(bundleClass);
    env->DeleteLocalRef(bridgeObject);
    env->DeleteLocalRef(bridgeClass);

    LSPLANT_LOGI("event=activity_hook_install_result success=%d package=%s",
            installed ? 1 : 0, packageName);
    return installed;
}

void activityBlockingWorker(JavaVM *vm, const std::string packageName) {
    JNIEnv *env = nullptr;
    jint attachStatus = JNI_ERR;
#ifdef __ANDROID__
    if (vm != nullptr) attachStatus = vm->AttachCurrentThread(&env, nullptr);
#else
    if (vm != nullptr) attachStatus = vm->AttachCurrentThread(reinterpret_cast<void **>(&env), nullptr);
#endif
    if (attachStatus != JNI_OK || env == nullptr) {
        LSPLANT_LOGE("event=activity_hook_worker_failed reason=attach_thread status=%d", attachStatus);
        return;
    }

    jclass activityThread = env->FindClass("android/app/ActivityThread");
    if (activityThread == nullptr) {
        clearException(env, "activity_find_ActivityThread");
        LSPLANT_LOGE("event=activity_hook_worker_failed reason=ActivityThread_not_found");
        vm->DetachCurrentThread();
        return;
    }
    jmethodID currentApplication = env->GetStaticMethodID(
            activityThread, "currentApplication", "()Landroid/app/Application;");
    if (currentApplication == nullptr) {
        clearException(env, "activity_lookup_currentApplication");
        env->DeleteLocalRef(activityThread);
        vm->DetachCurrentThread();
        return;
    }

    bool installed = false;
    int contextRetryCount = 0;
    constexpr int kMaxContextRetries = 120; // Up to 30 seconds while boot grants settle.
    LSPLANT_LOGI("event=activity_hook_waiting_for_application package=%s", packageName.c_str());
    for (int attempt = 0; attempt < 600 && !installed; ++attempt) {
        env->PushLocalFrame(48);
        jobject application = env->CallStaticObjectMethod(activityThread, currentApplication);
        if (env->ExceptionCheck()) {
            clearException(env, "activity_poll_currentApplication");
        } else if (application != nullptr) {
            bool retryableContextFailure = false;
            installed = installActivityBlockingHook(
                    env, application, packageName.c_str(), &retryableContextFailure);
            if (!installed && retryableContextFailure
                    && contextRetryCount < kMaxContextRetries) {
                ++contextRetryCount;
                if (contextRetryCount == 1 || contextRetryCount % 10 == 0) {
                    LSPLANT_LOGW("event=activity_context_retry package=%s retry=%d",
                            packageName.c_str(), contextRetryCount);
                }
                env->PopLocalFrame(nullptr);
                std::this_thread::sleep_for(std::chrono::milliseconds(250));
                continue;
            }
            if (!installed) {
                LSPLANT_LOGE("event=activity_hook_install_result success=0 reason=%s package=%s attempt=%d",
                        retryableContextFailure ? "module_context_retry_timeout" : "install_failed",
                        packageName.c_str(), attempt + 1);
            }
        }
        env->PopLocalFrame(nullptr);
        if (!installed) std::this_thread::sleep_for(std::chrono::milliseconds(100));
        if (contextRetryCount >= kMaxContextRetries) break;
    }

    if (!installed && contextRetryCount < kMaxContextRetries) {
        LSPLANT_LOGE("event=activity_hook_install_result success=0 reason=application_timeout package=%s",
                packageName.c_str());
    }
    env->DeleteLocalRef(activityThread);
    vm->DetachCurrentThread();
}

bool installApiTestHook(
        JNIEnv *env,
        jclass bridgeClass,
        jobject bridgeObject,
        jclass classClass,
        jclass objectArrayClass,
        jclass targetClass,
        const char *targetClassName,
        const char *targetMethodName,
        const std::vector<jclass> &parameterTypes,
        const char *callbackMethodName) {
    if (env == nullptr || bridgeClass == nullptr || bridgeObject == nullptr
            || classClass == nullptr || objectArrayClass == nullptr || targetClass == nullptr
            || targetClassName == nullptr || targetMethodName == nullptr
            || callbackMethodName == nullptr) {
        return false;
    }

    jmethodID getDeclaredMethod = env->GetMethodID(
            classClass,
            "getDeclaredMethod",
            "(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;");
    if (getDeclaredMethod == nullptr) {
        clearException(env, "api_test_lookup_getDeclaredMethod");
        return false;
    }

    jobjectArray methodParameters = env->NewObjectArray(
            static_cast<jsize>(parameterTypes.size()), classClass, nullptr);
    if (methodParameters != nullptr) {
        for (jsize i = 0; i < static_cast<jsize>(parameterTypes.size()); ++i) {
            env->SetObjectArrayElement(methodParameters, i, parameterTypes[static_cast<size_t>(i)]);
        }
    }
    jstring targetName = env->NewStringUTF(targetMethodName);
    jobject targetMethod = (methodParameters == nullptr || targetName == nullptr)
            ? nullptr
            : env->CallObjectMethod(targetClass, getDeclaredMethod, targetName, methodParameters);
    clearException(env, "api_test_resolve_target_method");

    jobjectArray callbackParameters = env->NewObjectArray(1, classClass, nullptr);
    if (callbackParameters != nullptr) {
        env->SetObjectArrayElement(callbackParameters, 0, objectArrayClass);
    }
    jstring callbackName = env->NewStringUTF(callbackMethodName);
    jobject callbackMethod = (callbackParameters == nullptr || callbackName == nullptr)
            ? nullptr
            : env->CallObjectMethod(bridgeClass, getDeclaredMethod, callbackName, callbackParameters);
    clearException(env, "api_test_resolve_callback_method");

    if (methodParameters != nullptr) env->DeleteLocalRef(methodParameters);
    if (targetName != nullptr) env->DeleteLocalRef(targetName);
    if (callbackParameters != nullptr) env->DeleteLocalRef(callbackParameters);
    if (callbackName != nullptr) env->DeleteLocalRef(callbackName);

    if (targetMethod == nullptr || callbackMethod == nullptr) {
        if (targetMethod != nullptr) env->DeleteLocalRef(targetMethod);
        if (callbackMethod != nullptr) env->DeleteLocalRef(callbackMethod);
        LSPLANT_LOGE("event=api_hook_resolve_failed target=%s.%s parameter_count=%zu",
                targetClassName, targetMethodName, parameterTypes.size());
        return false;
    }

    {
        std::lock_guard<std::mutex> lock(g_api_test_mutex);
        for (const RuntimeHookReferences &existing : g_runtime_hook_references) {
            if (existing.target_method != nullptr
                    && env->IsSameObject(existing.target_method, targetMethod) == JNI_TRUE) {
                env->DeleteLocalRef(targetMethod);
                env->DeleteLocalRef(callbackMethod);
                LSPLANT_LOGI("event=api_hook_already_installed target=%s.%s parameter_count=%zu",
                        targetClassName, targetMethodName, parameterTypes.size());
                return true;
            }
        }
    }

    RuntimeHookReferences references;
    references.target_method = env->NewGlobalRef(targetMethod);
    references.callback_object = env->NewGlobalRef(bridgeObject);
    references.callback_method = env->NewGlobalRef(callbackMethod);
    references.callback_class = reinterpret_cast<jclass>(env->NewGlobalRef(bridgeClass));
    if (references.target_method == nullptr || references.callback_object == nullptr
            || references.callback_method == nullptr || references.callback_class == nullptr) {
        clearException(env, "api_test_create_global_refs");
        if (references.target_method) env->DeleteGlobalRef(references.target_method);
        if (references.callback_object) env->DeleteGlobalRef(references.callback_object);
        if (references.callback_method) env->DeleteGlobalRef(references.callback_method);
        if (references.callback_class) env->DeleteGlobalRef(references.callback_class);
        env->DeleteLocalRef(targetMethod);
        env->DeleteLocalRef(callbackMethod);
        return false;
    }

    jobject backup = lsplant::Hook(env, targetMethod, bridgeObject, callbackMethod);
    clearException(env, "api_test_lsplant_Hook");
    if (backup == nullptr) {
        env->DeleteGlobalRef(references.target_method);
        env->DeleteGlobalRef(references.callback_object);
        env->DeleteGlobalRef(references.callback_method);
        env->DeleteGlobalRef(references.callback_class);
        env->DeleteLocalRef(targetMethod);
        env->DeleteLocalRef(callbackMethod);
        LSPLANT_LOGE("event=api_hook_install_result success=0 target=%s.%s parameter_count=%zu reason=lsplant_hook_failed",
                targetClassName, targetMethodName, parameterTypes.size());
        return false;
    }

    references.backup_method = backup;
    {
        std::lock_guard<std::mutex> lock(g_api_test_mutex);
        g_runtime_hook_references.push_back(references);
    }
    LSPLANT_LOGI("event=api_hook_installed target=%s.%s parameter_count=%zu",
            targetClassName, targetMethodName, parameterTypes.size());
    env->DeleteLocalRef(targetMethod);
    env->DeleteLocalRef(callbackMethod);
    return true;
}

bool installApiBlockingTestHooks(
        JNIEnv *env,
        jobject targetApplication,
        const char *packageName,
        bool *retryableContextFailure) {
    if (retryableContextFailure != nullptr) *retryableContextFailure = false;
    if (env == nullptr || targetApplication == nullptr || packageName == nullptr) return false;

    jclass contextClass = env->FindClass("android/content/Context");
    if (contextClass == nullptr) {
        clearException(env, "api_test_find_Context");
        return false;
    }
    jmethodID createPackageContext = env->GetMethodID(
            contextClass, "createPackageContext", "(Ljava/lang/String;I)Landroid/content/Context;");
    if (createPackageContext == nullptr) {
        clearException(env, "api_test_lookup_createPackageContext");
        env->DeleteLocalRef(contextClass);
        return false;
    }

    if (!verifyModuleSigningCertificate(env, targetApplication, retryableContextFailure)) {
        LSPLANT_LOGE("event=api_test_install_result success=0 reason=module_signature_verification_failed");
        env->DeleteLocalRef(contextClass);
        return false;
    }
    if (!persistSettingsUriGrant(env, targetApplication, packageName)) {
        if (retryableContextFailure != nullptr) *retryableContextFailure = true;
        env->DeleteLocalRef(contextClass);
        return false;
    }
    jstring modulePackage = env->NewStringUTF(kModulePackage);
    constexpr jint kIncludeCodeAndIgnoreSecurity = 0x00000001 | 0x00000002;
    jobject moduleContext = modulePackage == nullptr ? nullptr
            : env->CallObjectMethod(targetApplication, createPackageContext,
                    modulePackage, kIncludeCodeAndIgnoreSecurity);
    if (modulePackage != nullptr) env->DeleteLocalRef(modulePackage);
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(contextClass);
    if (moduleContext == nullptr) {
        if (retryableContextFailure != nullptr) *retryableContextFailure = true;
        return false;
    }

    jclass moduleContextClass = env->GetObjectClass(moduleContext);
    jmethodID getClassLoader = moduleContextClass == nullptr ? nullptr
            : env->GetMethodID(moduleContextClass, "getClassLoader", "()Ljava/lang/ClassLoader;");
    jobject moduleClassLoader = getClassLoader == nullptr ? nullptr
            : env->CallObjectMethod(moduleContext, getClassLoader);
    clearException(env, "api_test_get_module_classloader");
    if (moduleContextClass != nullptr) env->DeleteLocalRef(moduleContextClass);
    if (moduleClassLoader == nullptr) {
        env->DeleteLocalRef(moduleContext);
        LSPLANT_LOGE("event=api_hook_install_result success=0 reason=module_classloader_missing");
        return false;
    }

    jclass bridgeClass = loadAppClass(env, moduleClassLoader, kApiBlockingTestBridgeClass);
    env->DeleteLocalRef(moduleClassLoader);
    if (bridgeClass == nullptr) {
        env->DeleteLocalRef(moduleContext);
        LSPLANT_LOGE("event=api_hook_install_result success=0 reason=bridge_class_missing");
        return false;
    }

    jmethodID constructor = env->GetMethodID(
            bridgeClass, "<init>", "(Landroid/content/Context;Ljava/lang/String;)V");
    jmethodID isReady = env->GetMethodID(bridgeClass, "isReady", "()Z");
    if (constructor == nullptr || isReady == nullptr) {
        clearException(env, "api_test_lookup_bridge_methods");
        env->DeleteLocalRef(bridgeClass);
        env->DeleteLocalRef(moduleContext);
        return false;
    }
    jstring packageString = env->NewStringUTF(packageName);
    jobject bridgeObject = packageString == nullptr ? nullptr
            : env->NewObject(bridgeClass, constructor, targetApplication, packageString);
    if (packageString != nullptr) env->DeleteLocalRef(packageString);
    clearException(env, "api_test_construct_bridge");
    env->DeleteLocalRef(moduleContext);
    if (bridgeObject == nullptr) {
        env->DeleteLocalRef(bridgeClass);
        LSPLANT_LOGE("event=api_hook_install_result success=0 reason=bridge_construction_failed");
        return false;
    }

    if (env->CallBooleanMethod(bridgeObject, isReady) != JNI_TRUE || env->ExceptionCheck()) {
        clearException(env, "api_test_bridge_isReady");
        env->DeleteLocalRef(bridgeObject);
        env->DeleteLocalRef(bridgeClass);
        LSPLANT_LOGE("event=api_hook_install_result success=0 reason=bridge_not_ready");
        return false;
    }

    jclass applicationClass = env->GetObjectClass(targetApplication);
    jmethodID getAppClassLoader = applicationClass == nullptr ? nullptr
            : env->GetMethodID(applicationClass, "getClassLoader", "()Ljava/lang/ClassLoader;");
    jobject appClassLoader = getAppClassLoader == nullptr ? nullptr
            : env->CallObjectMethod(targetApplication, getAppClassLoader);
    clearException(env, "api_test_get_target_classloader");
    if (applicationClass != nullptr) env->DeleteLocalRef(applicationClass);
    if (appClassLoader == nullptr) {
        env->DeleteLocalRef(bridgeObject);
        env->DeleteLocalRef(bridgeClass);
        LSPLANT_LOGE("event=api_hook_install_result success=0 reason=target_classloader_missing");
        return false;
    }

    jclass bannerClass = loadAppClass(env, appClassLoader, "com.google.ads.AdView");
    jclass interstitialClass = loadAppClass(env, appClassLoader, "com.google.ads.InterstitialAd");
    jclass loaderClass = loadAppClass(env, appClassLoader, "com.google.android.ads.AdLoader");
    env->DeleteLocalRef(appClassLoader);
    jclass classClass = env->FindClass("java/lang/Class");
    jclass objectArrayClass = env->FindClass("[Ljava/lang/Object;");
    jclass stringClass = env->FindClass("java/lang/String");
    jclass integerClass = env->FindClass("java/lang/Integer");
    jclass booleanClass = env->FindClass("java/lang/Boolean");
    if (bannerClass == nullptr || interstitialClass == nullptr || loaderClass == nullptr
            || classClass == nullptr || objectArrayClass == nullptr || stringClass == nullptr
            || integerClass == nullptr || booleanClass == nullptr) {
        clearException(env, "api_test_find_sdk_classes");
        if (bannerClass) env->DeleteLocalRef(bannerClass);
        if (interstitialClass) env->DeleteLocalRef(interstitialClass);
        if (loaderClass) env->DeleteLocalRef(loaderClass);
        if (classClass) env->DeleteLocalRef(classClass);
        if (objectArrayClass) env->DeleteLocalRef(objectArrayClass);
        if (stringClass) env->DeleteLocalRef(stringClass);
        if (integerClass) env->DeleteLocalRef(integerClass);
        if (booleanClass) env->DeleteLocalRef(booleanClass);
        env->DeleteLocalRef(bridgeObject);
        env->DeleteLocalRef(bridgeClass);
        LSPLANT_LOGE("event=api_hook_install_result success=0 reason=sdk_test_class_missing");
        return false;
    }

    int installed = 0;
    const int expected = 6;
    if (installApiTestHook(env, bridgeClass, bridgeObject, classClass,
            objectArrayClass, bannerClass, "com.google.ads.AdView", "loadAd", {}, "onBannerLoad")) ++installed;
    if (installApiTestHook(env, bridgeClass, bridgeObject, classClass,
            objectArrayClass, bannerClass, "com.google.ads.AdView", "loadAd", {stringClass},
            "onBannerLoadWithRequest")) ++installed;
    if (installApiTestHook(env, bridgeClass, bridgeObject, classClass,
            objectArrayClass, interstitialClass, "com.google.ads.InterstitialAd", "loadAd",
            {stringClass, integerClass}, "onInterstitialLoad")) ++installed;
    if (installApiTestHook(env, bridgeClass, bridgeObject, classClass,
            objectArrayClass, interstitialClass, "com.google.ads.InterstitialAd", "show",
            {stringClass, integerClass, booleanClass}, "onInterstitialShow")) ++installed;
    if (installApiTestHook(env, bridgeClass, bridgeObject, classClass,
            objectArrayClass, interstitialClass, "com.google.ads.InterstitialAd", "isLoaded",
            {}, "onInterstitialIsLoaded")) ++installed;
    if (installApiTestHook(env, bridgeClass, bridgeObject, classClass,
            objectArrayClass, loaderClass, "com.google.android.ads.AdLoader", "loadAd",
            {stringClass, integerClass, booleanClass}, "onAdLoaderLoad")) ++installed;

    env->DeleteLocalRef(bannerClass);
    env->DeleteLocalRef(interstitialClass);
    env->DeleteLocalRef(loaderClass);
    env->DeleteLocalRef(classClass);
    env->DeleteLocalRef(objectArrayClass);
    env->DeleteLocalRef(stringClass);
    env->DeleteLocalRef(integerClass);
    env->DeleteLocalRef(booleanClass);
    env->DeleteLocalRef(bridgeObject);
    env->DeleteLocalRef(bridgeClass);

    LSPLANT_LOGI("event=api_hook_install_summary package=%s installed=%d expected=%d",
            packageName, installed, expected);
    return installed == expected;
}

void apiBlockingTestWorker(JavaVM *vm, const std::string packageName) {
    JNIEnv *env = nullptr;
    jint attachStatus = JNI_ERR;
#ifdef __ANDROID__
    if (vm != nullptr) attachStatus = vm->AttachCurrentThread(&env, nullptr);
#else
    if (vm != nullptr) attachStatus = vm->AttachCurrentThread(reinterpret_cast<void **>(&env), nullptr);
#endif
    if (attachStatus != JNI_OK || env == nullptr) {
        LSPLANT_LOGE("event=api_hook_worker_failed reason=attach_thread status=%d", attachStatus);
        return;
    }

    jclass activityThread = env->FindClass("android/app/ActivityThread");
    if (activityThread == nullptr) {
        clearException(env, "api_test_find_ActivityThread");
        vm->DetachCurrentThread();
        return;
    }
    jmethodID currentApplication = env->GetStaticMethodID(
            activityThread, "currentApplication", "()Landroid/app/Application;");
    if (currentApplication == nullptr) {
        clearException(env, "api_test_lookup_currentApplication");
        env->DeleteLocalRef(activityThread);
        vm->DetachCurrentThread();
        return;
    }

    bool installed = false;
    int contextRetryCount = 0;
    constexpr int kMaxContextRetries = 120;
    LSPLANT_LOGI("event=api_hook_waiting_for_application package=%s", packageName.c_str());
    for (int attempt = 0; attempt < 600 && !installed; ++attempt) {
        env->PushLocalFrame(64);
        jobject application = env->CallStaticObjectMethod(activityThread, currentApplication);
        if (env->ExceptionCheck()) {
            clearException(env, "api_test_poll_currentApplication");
        } else if (application != nullptr) {
            bool retryableContextFailure = false;
            installed = installApiBlockingTestHooks(
                    env, application, packageName.c_str(), &retryableContextFailure);
            if (!installed && retryableContextFailure
                    && contextRetryCount < kMaxContextRetries) {
                ++contextRetryCount;
                if (contextRetryCount == 1 || contextRetryCount % 10 == 0) {
                    LSPLANT_LOGW("event=api_hook_context_retry package=%s retry=%d",
                            packageName.c_str(), contextRetryCount);
                }
                env->PopLocalFrame(nullptr);
                std::this_thread::sleep_for(std::chrono::milliseconds(250));
                continue;
            }
            if (!installed) {
                LSPLANT_LOGE("event=api_hook_install_result success=0 reason=permanent_install_failure package=%s attempt=%d",
                        packageName.c_str(), attempt + 1);
                env->PopLocalFrame(nullptr);
                break;
            }
        }
        env->PopLocalFrame(nullptr);
        if (!installed) std::this_thread::sleep_for(std::chrono::milliseconds(100));
        if (contextRetryCount >= kMaxContextRetries) break;
    }

    if (!installed && contextRetryCount < kMaxContextRetries) {
        LSPLANT_LOGE("event=api_hook_install_result success=0 reason=application_timeout package=%s",
                packageName.c_str());
    }
    env->DeleteLocalRef(activityThread);
    vm->DetachCurrentThread();
}


bool installApiBlockingRuntime(
        JNIEnv *env, jobject targetApplication, const char *packageName,
        bool *retryableContextFailure) {
    if (retryableContextFailure != nullptr) *retryableContextFailure = false;
    if (env == nullptr || targetApplication == nullptr || packageName == nullptr) return false;

    jclass contextClass = env->FindClass("android/content/Context");
    if (contextClass == nullptr) {
        clearException(env, "api_runtime_find_Context");
        return false;
    }
    jmethodID createPackageContext = env->GetMethodID(
            contextClass, "createPackageContext",
            "(Ljava/lang/String;I)Landroid/content/Context;");
    jmethodID getClassLoader = env->GetMethodID(
            contextClass, "getClassLoader", "()Ljava/lang/ClassLoader;");
    if (createPackageContext == nullptr || getClassLoader == nullptr) {
        clearException(env, "api_runtime_lookup_context_methods");
        env->DeleteLocalRef(contextClass);
        return false;
    }

    if (!verifyModuleSigningCertificate(env, targetApplication, retryableContextFailure)) {
        LSPLANT_LOGE("event=api_blocking_install_result success=0 reason=module_signature_verification_failed");
        env->DeleteLocalRef(contextClass);
        return false;
    }
    if (!persistSettingsUriGrant(env, targetApplication, packageName)) {
        if (retryableContextFailure != nullptr) *retryableContextFailure = true;
        env->DeleteLocalRef(contextClass);
        return false;
    }
    jstring modulePackage = env->NewStringUTF(kModulePackage);
    constexpr jint kIncludeCodeAndIgnoreSecurity = 0x00000001 | 0x00000002;
    jobject moduleContext = modulePackage == nullptr ? nullptr
            : env->CallObjectMethod(targetApplication, createPackageContext,
                    modulePackage, kIncludeCodeAndIgnoreSecurity);
    if (modulePackage != nullptr) env->DeleteLocalRef(modulePackage);
    if (env->ExceptionCheck()) {
        clearException(env, "api_runtime_create_module_context");
    }
    if (moduleContext == nullptr) {
        if (retryableContextFailure != nullptr) *retryableContextFailure = true;
        env->DeleteLocalRef(contextClass);
        return false;
    }

    jobject moduleClassLoader = env->CallObjectMethod(moduleContext, getClassLoader);
    jobject targetClassLoader = env->CallObjectMethod(targetApplication, getClassLoader);
    clearException(env, "api_runtime_get_classloaders");
    if (moduleClassLoader == nullptr || targetClassLoader == nullptr) {
        if (moduleClassLoader != nullptr) env->DeleteLocalRef(moduleClassLoader);
        if (targetClassLoader != nullptr) env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        env->DeleteLocalRef(contextClass);
        LSPLANT_LOGE("event=api_blocking_install_result success=0 reason=classloader_missing package=%s",
                packageName);
        return false;
    }

    jclass bridgeClass = loadAppClass(env, moduleClassLoader, kApiBlockingRuntimeBridgeClass);
    if (bridgeClass == nullptr) {
        env->DeleteLocalRef(moduleClassLoader);
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        env->DeleteLocalRef(contextClass);
        LSPLANT_LOGE("event=api_blocking_install_result success=0 reason=bridge_class_missing package=%s",
                packageName);
        return false;
    }

    JNINativeMethod nativeMethods[] = {
            {const_cast<char *>("nativeInstallHook"),
             const_cast<char *>("(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/reflect/Method;)Z"),
             reinterpret_cast<void *>(nativeInstallRuntimeMethodHook)}
    };
    const jint registerStatus = env->RegisterNatives(bridgeClass, nativeMethods, 1);
    clearException(env, "api_runtime_register_natives");
    if (registerStatus != JNI_OK) {
        env->DeleteLocalRef(bridgeClass);
        env->DeleteLocalRef(moduleClassLoader);
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        env->DeleteLocalRef(contextClass);
        LSPLANT_LOGE("event=api_blocking_install_result success=0 reason=register_natives_failed status=%d package=%s",
                registerStatus, packageName);
        return false;
    }

    jmethodID constructor = env->GetMethodID(
            bridgeClass, "<init>",
            "(Landroid/content/Context;Ljava/lang/String;Ljava/lang/ClassLoader;)V");
    jmethodID install = env->GetMethodID(bridgeClass, "install", "()Z");
    if (constructor == nullptr || install == nullptr) {
        clearException(env, "api_runtime_lookup_bridge_methods");
        env->DeleteLocalRef(bridgeClass);
        env->DeleteLocalRef(moduleClassLoader);
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        env->DeleteLocalRef(contextClass);
        LSPLANT_LOGE("event=api_blocking_install_result success=0 reason=bridge_api_missing package=%s",
                packageName);
        return false;
    }

    jstring packageString = env->NewStringUTF(packageName);
    jobject bridgeObject = packageString == nullptr ? nullptr
            : env->NewObject(bridgeClass, constructor,
                    targetApplication, packageString, targetClassLoader);
    if (packageString != nullptr) env->DeleteLocalRef(packageString);
    clearException(env, "api_runtime_construct_bridge");
    if (bridgeObject == nullptr) {
        env->DeleteLocalRef(bridgeClass);
        env->DeleteLocalRef(moduleClassLoader);
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        env->DeleteLocalRef(contextClass);
        LSPLANT_LOGE("event=api_blocking_install_result success=0 reason=bridge_construction_failed package=%s",
                packageName);
        return false;
    }

    const jboolean installed = env->CallBooleanMethod(bridgeObject, install);
    clearException(env, "api_runtime_bridge_install");

    env->DeleteLocalRef(bridgeObject);
    env->DeleteLocalRef(bridgeClass);
    env->DeleteLocalRef(moduleClassLoader);
    env->DeleteLocalRef(targetClassLoader);
    env->DeleteLocalRef(moduleContext);
    env->DeleteLocalRef(contextClass);

    LSPLANT_LOGI("event=api_blocking_install_result success=%d package=%s",
            installed == JNI_TRUE ? 1 : 0, packageName);
    return installed == JNI_TRUE;
}


bool installNameBlockingRuntime(
        JNIEnv *env, jobject targetApplication, const char *packageName,
        bool *retryableContextFailure) {
    if (retryableContextFailure != nullptr) *retryableContextFailure = false;
    if (env == nullptr || targetApplication == nullptr || packageName == nullptr) return false;

    jclass contextClass = env->FindClass("android/content/Context");
    if (contextClass == nullptr) {
        clearException(env, "name_runtime_find_Context");
        return false;
    }
    jmethodID createPackageContext = env->GetMethodID(
            contextClass, "createPackageContext",
            "(Ljava/lang/String;I)Landroid/content/Context;");
    jmethodID getClassLoader = env->GetMethodID(
            contextClass, "getClassLoader", "()Ljava/lang/ClassLoader;");
    if (createPackageContext == nullptr || getClassLoader == nullptr) {
        clearException(env, "name_runtime_lookup_context_methods");
        env->DeleteLocalRef(contextClass);
        return false;
    }

    if (!verifyModuleSigningCertificate(env, targetApplication, retryableContextFailure)) {
        LSPLANT_LOGE("event=name_blocking_install_result success=0 reason=module_signature_verification_failed");
        env->DeleteLocalRef(contextClass);
        return false;
    }
    if (!persistSettingsUriGrant(env, targetApplication, packageName)) {
        if (retryableContextFailure != nullptr) *retryableContextFailure = true;
        env->DeleteLocalRef(contextClass);
        return false;
    }
    jstring modulePackage = env->NewStringUTF(kModulePackage);
    constexpr jint kIncludeCodeAndIgnoreSecurity = 0x00000001 | 0x00000002;
    jobject moduleContext = modulePackage == nullptr ? nullptr
            : env->CallObjectMethod(targetApplication, createPackageContext,
                    modulePackage, kIncludeCodeAndIgnoreSecurity);
    if (modulePackage != nullptr) env->DeleteLocalRef(modulePackage);
    if (env->ExceptionCheck()) clearException(env, "name_runtime_create_module_context");
    if (moduleContext == nullptr) {
        if (retryableContextFailure != nullptr) *retryableContextFailure = true;
        env->DeleteLocalRef(contextClass);
        return false;
    }

    jobject moduleClassLoader = env->CallObjectMethod(moduleContext, getClassLoader);
    jobject targetClassLoader = env->CallObjectMethod(targetApplication, getClassLoader);
    clearException(env, "name_runtime_get_classloaders");
    if (moduleClassLoader == nullptr || targetClassLoader == nullptr) {
        if (moduleClassLoader != nullptr) env->DeleteLocalRef(moduleClassLoader);
        if (targetClassLoader != nullptr) env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        env->DeleteLocalRef(contextClass);
        LSPLANT_LOGE("event=name_blocking_install_result success=0 reason=classloader_missing package=%s",
                packageName);
        return false;
    }

    jclass bridgeClass = loadAppClass(env, moduleClassLoader, kNameBlockingBridgeClass);
    if (bridgeClass == nullptr) {
        env->DeleteLocalRef(moduleClassLoader);
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        env->DeleteLocalRef(contextClass);
        LSPLANT_LOGE("event=name_blocking_install_result success=0 reason=bridge_class_missing package=%s",
                packageName);
        return false;
    }

    JNINativeMethod nativeMethods[] = {
            {const_cast<char *>("nativeInstallHook"),
             const_cast<char *>("(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/reflect/Method;)Z"),
             reinterpret_cast<void *>(nativeInstallRuntimeMethodHook)}
    };
    const jint registerStatus = env->RegisterNatives(bridgeClass, nativeMethods, 1);
    clearException(env, "name_runtime_register_natives");
    if (registerStatus != JNI_OK) {
        env->DeleteLocalRef(bridgeClass);
        env->DeleteLocalRef(moduleClassLoader);
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        env->DeleteLocalRef(contextClass);
        LSPLANT_LOGE("event=name_blocking_install_result success=0 reason=register_natives_failed status=%d package=%s",
                registerStatus, packageName);
        return false;
    }

    jmethodID constructor = env->GetMethodID(
            bridgeClass, "<init>",
            "(Landroid/content/Context;Ljava/lang/String;Ljava/lang/ClassLoader;)V");
    jmethodID install = env->GetMethodID(bridgeClass, "install", "()Z");
    if (constructor == nullptr || install == nullptr) {
        clearException(env, "name_runtime_lookup_bridge_methods");
        env->DeleteLocalRef(bridgeClass);
        env->DeleteLocalRef(moduleClassLoader);
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        env->DeleteLocalRef(contextClass);
        LSPLANT_LOGE("event=name_blocking_install_result success=0 reason=bridge_api_missing package=%s",
                packageName);
        return false;
    }

    jstring packageString = env->NewStringUTF(packageName);
    jobject bridgeObject = packageString == nullptr ? nullptr
            : env->NewObject(bridgeClass, constructor,
                    targetApplication, packageString, targetClassLoader);
    if (packageString != nullptr) env->DeleteLocalRef(packageString);
    clearException(env, "name_runtime_construct_bridge");
    if (bridgeObject == nullptr) {
        env->DeleteLocalRef(bridgeClass);
        env->DeleteLocalRef(moduleClassLoader);
        env->DeleteLocalRef(targetClassLoader);
        env->DeleteLocalRef(moduleContext);
        env->DeleteLocalRef(contextClass);
        LSPLANT_LOGE("event=name_blocking_install_result success=0 reason=bridge_construction_failed package=%s",
                packageName);
        return false;
    }

    const jboolean installed = env->CallBooleanMethod(bridgeObject, install);
    clearException(env, "name_runtime_bridge_install");

    env->DeleteLocalRef(bridgeObject);
    env->DeleteLocalRef(bridgeClass);
    env->DeleteLocalRef(moduleClassLoader);
    env->DeleteLocalRef(targetClassLoader);
    env->DeleteLocalRef(moduleContext);
    env->DeleteLocalRef(contextClass);

    LSPLANT_LOGI("event=name_blocking_install_result success=%d package=%s",
            installed == JNI_TRUE ? 1 : 0, packageName);
    return installed == JNI_TRUE;
}

void apiBlockingRuntimeWorker(JavaVM *vm, const std::string packageName) {
    JNIEnv *env = nullptr;
    jint attachStatus = JNI_ERR;
#ifdef __ANDROID__
    if (vm != nullptr) attachStatus = vm->AttachCurrentThread(&env, nullptr);
#else
    if (vm != nullptr) attachStatus = vm->AttachCurrentThread(reinterpret_cast<void **>(&env), nullptr);
#endif
    if (attachStatus != JNI_OK || env == nullptr) {
        LSPLANT_LOGE("event=api_blocking_worker_failed reason=attach_thread status=%d", attachStatus);
        return;
    }

    jclass activityThread = env->FindClass("android/app/ActivityThread");
    if (activityThread == nullptr) {
        clearException(env, "api_runtime_find_ActivityThread");
        vm->DetachCurrentThread();
        return;
    }
    jmethodID currentApplication = env->GetStaticMethodID(
            activityThread, "currentApplication", "()Landroid/app/Application;");
    if (currentApplication == nullptr) {
        clearException(env, "api_runtime_lookup_currentApplication");
        env->DeleteLocalRef(activityThread);
        vm->DetachCurrentThread();
        return;
    }

    bool installed = false;
    int contextRetryCount = 0;
    constexpr int kMaxContextRetries = 120;
    LSPLANT_LOGI("event=api_blocking_waiting_for_application package=%s", packageName.c_str());
    for (int attempt = 0; attempt < 600 && !installed; ++attempt) {
        env->PushLocalFrame(64);
        jobject application = env->CallStaticObjectMethod(activityThread, currentApplication);
        if (env->ExceptionCheck()) {
            clearException(env, "api_runtime_poll_currentApplication");
        } else if (application != nullptr) {
            bool retryableContextFailure = false;
            installed = installApiBlockingRuntime(
                    env, application, packageName.c_str(), &retryableContextFailure);
            if (!installed && retryableContextFailure
                    && contextRetryCount < kMaxContextRetries) {
                ++contextRetryCount;
                if (contextRetryCount == 1 || contextRetryCount % 10 == 0) {
                    LSPLANT_LOGW("event=api_blocking_context_retry package=%s retry=%d",
                            packageName.c_str(), contextRetryCount);
                }
                env->PopLocalFrame(nullptr);
                std::this_thread::sleep_for(std::chrono::milliseconds(250));
                continue;
            }
            if (!installed) {
                LSPLANT_LOGE("event=api_blocking_install_result success=0 reason=install_failed package=%s attempt=%d",
                        packageName.c_str(), attempt + 1);
                env->PopLocalFrame(nullptr);
                break;
            }
        }
        env->PopLocalFrame(nullptr);
        if (!installed) std::this_thread::sleep_for(std::chrono::milliseconds(100));
        if (contextRetryCount >= kMaxContextRetries) break;
    }

    if (!installed && contextRetryCount < kMaxContextRetries) {
        LSPLANT_LOGE("event=api_blocking_install_result success=0 reason=application_timeout package=%s",
                packageName.c_str());
    }
    env->DeleteLocalRef(activityThread);
    vm->DetachCurrentThread();
}


void nameBlockingWorker(JavaVM *vm, const std::string packageName) {
    JNIEnv *env = nullptr;
    jint attachStatus = JNI_ERR;
#ifdef __ANDROID__
    if (vm != nullptr) attachStatus = vm->AttachCurrentThread(&env, nullptr);
#else
    if (vm != nullptr) attachStatus = vm->AttachCurrentThread(reinterpret_cast<void **>(&env), nullptr);
#endif
    if (attachStatus != JNI_OK || env == nullptr) {
        LSPLANT_LOGE("event=name_blocking_worker_failed reason=attach_thread status=%d", attachStatus);
        return;
    }

    jclass activityThread = env->FindClass("android/app/ActivityThread");
    if (activityThread == nullptr) {
        clearException(env, "name_runtime_find_ActivityThread");
        vm->DetachCurrentThread();
        return;
    }
    jmethodID currentApplication = env->GetStaticMethodID(
            activityThread, "currentApplication", "()Landroid/app/Application;");
    if (currentApplication == nullptr) {
        clearException(env, "name_runtime_lookup_currentApplication");
        env->DeleteLocalRef(activityThread);
        vm->DetachCurrentThread();
        return;
    }

    bool installed = false;
    int contextRetryCount = 0;
    constexpr int kMaxContextRetries = 120;
    LSPLANT_LOGI("event=name_blocking_waiting_for_application package=%s", packageName.c_str());
    for (int attempt = 0; attempt < 600 && !installed; ++attempt) {
        env->PushLocalFrame(64);
        jobject application = env->CallStaticObjectMethod(activityThread, currentApplication);
        if (env->ExceptionCheck()) {
            clearException(env, "name_runtime_poll_currentApplication");
        } else if (application != nullptr) {
            bool retryableContextFailure = false;
            installed = installNameBlockingRuntime(
                    env, application, packageName.c_str(), &retryableContextFailure);
            if (!installed && retryableContextFailure
                    && contextRetryCount < kMaxContextRetries) {
                ++contextRetryCount;
                if (contextRetryCount == 1 || contextRetryCount % 10 == 0) {
                    LSPLANT_LOGW("event=name_blocking_context_retry package=%s retry=%d",
                            packageName.c_str(), contextRetryCount);
                }
                env->PopLocalFrame(nullptr);
                std::this_thread::sleep_for(std::chrono::milliseconds(250));
                continue;
            }
            if (!installed) {
                LSPLANT_LOGE("event=name_blocking_install_result success=0 reason=install_failed package=%s attempt=%d",
                        packageName.c_str(), attempt + 1);
                env->PopLocalFrame(nullptr);
                break;
            }
        }
        env->PopLocalFrame(nullptr);
        if (!installed) std::this_thread::sleep_for(std::chrono::milliseconds(100));
        if (contextRetryCount >= kMaxContextRetries) break;
    }

    if (!installed && contextRetryCount < kMaxContextRetries) {
        LSPLANT_LOGE("event=name_blocking_install_result success=0 reason=application_timeout package=%s",
                packageName.c_str());
    }
    env->DeleteLocalRef(activityThread);
    vm->DetachCurrentThread();
}

} // namespace

bool initializeLsPlant(JNIEnv *env) {
#if !defined(REMINMINGUARD_ENABLE_LSPLANT)
    (void) env;
    return false;
#else
    std::lock_guard<std::mutex> lock(g_init_mutex);
    if (g_init_attempted) return g_init_succeeded;
    g_init_attempted = true;

    if (env == nullptr) {
        LSPLANT_LOGE("event=init_failed reason=null_jni_env");
        return false;
    }

    g_art_handle = xdl_open("libart.so", XDL_DEFAULT);
    if (g_art_handle == nullptr) {
        LSPLANT_LOGE("event=init_failed reason=libart_not_found");
        return false;
    }

    lsplant::InitInfo info{
            .inline_hooker = inlineHooker,
            .inline_unhooker = inlineUnhooker,
            .art_symbol_resolver = resolveArtSymbol,
            .art_symbol_prefix_resolver = resolveArtSymbolPrefix,
            .executable_memory_allocator = {},
            .executable_memory_recycler = {},
    };

    g_init_succeeded = lsplant::Init(env, info);
    LSPLANT_LOGI("event=init_result success=%d", g_init_succeeded ? 1 : 0);

    // Do not unload this module after an initialization failure. LSPlant may
    // have installed some ART callbacks before discovering a missing symbol;
    // unloading could leave ART with function pointers into unmapped native code.
    return g_init_succeeded;
#endif
}

bool startJavaHookTest(JNIEnv *env, const char *packageName) {
#if !defined(REMINMINGUARD_ENABLE_LSPLANT)
    (void) env;
    (void) packageName;
    return false;
#else
    if (env == nullptr || packageName == nullptr || std::string_view(packageName) != kHookTestPackage) {
        return false;
    }

    JavaVM *vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK || vm == nullptr) {
        LSPLANT_LOGE("event=hook_test_worker_failed reason=JavaVM_unavailable");
        return false;
    }

    {
        std::lock_guard<std::mutex> lock(g_hook_test_mutex);
        if (g_hook_test_worker_started) return true;
        g_hook_test_worker_started = true;
    }

    LSPLANT_LOGI("event=hook_test_worker_start package=%s", packageName);
    std::thread(hookTestWorker, vm).detach();
    return true;
#endif
}


bool startWebViewUrlFilter(JNIEnv *env, const char *packageName, bool urlFilterEnabled) {
#if !defined(REMINMINGUARD_ENABLE_LSPLANT)
    (void) env;
    (void) packageName;
    (void) urlFilterEnabled;
    return false;
#else
    if (env == nullptr || packageName == nullptr || packageName[0] == '\0') return false;

    JavaVM *vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK || vm == nullptr) {
        LSPLANT_LOGE("event=url_filter_worker_failed reason=JavaVM_unavailable");
        return false;
    }

    {
        std::lock_guard<std::mutex> lock(g_url_filter_mutex);
        if (g_url_filter_worker_started) return true;
        g_url_filter_worker_started = true;
    }

    LSPLANT_LOGI("event=webview_hook_worker_start package=%s url_filter=%d",
            packageName, urlFilterEnabled ? 1 : 0);
    std::thread(webViewUrlFilterWorker, vm, std::string(packageName), urlFilterEnabled).detach();
    return true;
#endif
}


bool startActivityBlocking(JNIEnv *env, const char *packageName) {
#if !defined(REMINMINGUARD_ENABLE_LSPLANT)
    (void) env;
    (void) packageName;
    return false;
#else
    if (env == nullptr || packageName == nullptr || packageName[0] == '\0') return false;

    JavaVM *vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK || vm == nullptr) {
        LSPLANT_LOGE("event=activity_hook_worker_failed reason=JavaVM_unavailable");
        return false;
    }

    {
        std::lock_guard<std::mutex> lock(g_activity_blocking_mutex);
        if (g_activity_blocking_worker_started) return true;
        g_activity_blocking_worker_started = true;
    }

    LSPLANT_LOGI("event=activity_hook_worker_start package=%s", packageName);
    std::thread(activityBlockingWorker, vm, std::string(packageName)).detach();
    return true;
#endif
}

bool startApiBlockingTest(JNIEnv *env, const char *packageName) {
#if !defined(REMINMINGUARD_ENABLE_LSPLANT)
    (void) env;
    (void) packageName;
    return false;
#else
    if (env == nullptr || packageName == nullptr
            || std::string_view(packageName) != kApiBlockingTestPackage) {
        return false;
    }
    JavaVM *vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK || vm == nullptr) {
        LSPLANT_LOGE("event=api_hook_worker_failed reason=JavaVM_unavailable");
        return false;
    }
    {
        std::lock_guard<std::mutex> lock(g_api_test_mutex);
        if (g_api_test_worker_started) return true;
        g_api_test_worker_started = true;
    }
    LSPLANT_LOGI("event=api_hook_worker_start package=%s", packageName);
    std::thread(apiBlockingTestWorker, vm, std::string(packageName)).detach();
    return true;
#endif
}

bool startApiBlocking(JNIEnv *env, const char *packageName) {
#if !defined(REMINMINGUARD_ENABLE_LSPLANT)
    (void) env;
    (void) packageName;
    return false;
#else
    if (env == nullptr || packageName == nullptr || packageName[0] == '\0') return false;
    JavaVM *vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK || vm == nullptr) {
        LSPLANT_LOGE("event=api_blocking_worker_failed reason=JavaVM_unavailable");
        return false;
    }
    {
        std::lock_guard<std::mutex> lock(g_api_test_mutex);
        if (g_api_test_worker_started) return true;
        g_api_test_worker_started = true;
    }
    LSPLANT_LOGI("event=api_blocking_worker_start package=%s", packageName);
    std::thread(apiBlockingRuntimeWorker, vm, std::string(packageName)).detach();
    return true;
#endif
}

bool startNameBlocking(JNIEnv *env, const char *packageName) {
#if !defined(REMINMINGUARD_ENABLE_LSPLANT)
    (void) env;
    (void) packageName;
    return false;
#else
    if (env == nullptr || packageName == nullptr || packageName[0] == '\0') return false;
    JavaVM *vm = nullptr;
    if (env->GetJavaVM(&vm) != JNI_OK || vm == nullptr) {
        LSPLANT_LOGE("event=name_blocking_worker_failed reason=JavaVM_unavailable");
        return false;
    }
    {
        std::lock_guard<std::mutex> lock(g_name_blocking_mutex);
        if (g_name_blocking_worker_started) return true;
        g_name_blocking_worker_started = true;
    }
    LSPLANT_LOGI("event=name_blocking_worker_start package=%s", packageName);
    std::thread(nameBlockingWorker, vm, std::string(packageName)).detach();
    return true;
#endif
}
