#include <android/log.h>

#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <fstream>
#include <iterator>
#include <string>
#include <sys/stat.h>
#include <unistd.h>

#include "zygisk.hpp"
#include "lsplant_runtime.hpp"

namespace {

constexpr char kLogTag[] = "ReMinMinGuard-Zygisk";
constexpr char kModulePackage[] = "tw.fatminmin.xposed.minminguard.next";
constexpr char kSettingsFile[] = "shared_prefs/ModSettings.xml";
constexpr uint32_t kRequestMagic = 0x524D4D47; // "RMMG"
constexpr uint32_t kResponseMagic = 0x524D4D52; // "RMMR"
constexpr size_t kMaxPackageName = 256;

#if defined(REMINMINGUARD_DIAGNOSTICS)
#define RMMG_LOGI(...) __android_log_print(ANDROID_LOG_INFO, kLogTag, __VA_ARGS__)
#define RMMG_LOGW(...) __android_log_print(ANDROID_LOG_WARN, kLogTag, __VA_ARGS__)
#else
// Keep arguments type-checked while allowing the optimizer to remove all logging.
#define RMMG_LOGI(...) do { if (false) __android_log_print(ANDROID_LOG_INFO, kLogTag, __VA_ARGS__); } while (0)
#define RMMG_LOGW(...) do { if (false) __android_log_print(ANDROID_LOG_WARN, kLogTag, __VA_ARGS__); } while (0)
#endif

struct PolicyRequest {
    uint32_t magic;
    uint32_t userId;
    uint32_t packageLength;
    char packageName[kMaxPackageName];
};

struct PolicyResponse {
    uint32_t magic;
    uint8_t selected;
    uint8_t status; // 0=valid policy, 1=config unavailable/invalid
    // Bit 0: URL filtering is enabled for this selected package.
    uint16_t reserved;
};

bool readFully(int fd, void *buffer, size_t length) {
    auto *cursor = static_cast<unsigned char *>(buffer);
    size_t completed = 0;
    while (completed < length) {
        ssize_t count = read(fd, cursor + completed, length - completed);
        if (count == 0) return false;
        if (count < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        completed += static_cast<size_t>(count);
    }
    return true;
}

bool writeFully(int fd, const void *buffer, size_t length) {
    const auto *cursor = static_cast<const unsigned char *>(buffer);
    size_t completed = 0;
    while (completed < length) {
        ssize_t count = write(fd, cursor + completed, length - completed);
        if (count < 0) {
            if (errno == EINTR) continue;
            return false;
        }
        if (count == 0) return false;
        completed += static_cast<size_t>(count);
    }
    return true;
}

bool isValidPackageName(const std::string &name) {
    if (name.empty() || name.size() >= kMaxPackageName) return false;
    bool hasDot = false;
    for (char c : name) {
        const bool allowed = (c >= 'a' && c <= 'z')
                || (c >= 'A' && c <= 'Z')
                || (c >= '0' && c <= '9')
                || c == '_' || c == '.';
        if (!allowed) return false;
        if (c == '.') hasDot = true;
    }
    return hasDot;
}

std::string jstringToString(JNIEnv *env, jstring value) {
    if (env == nullptr || value == nullptr) return {};
    const char *utf = env->GetStringUTFChars(value, nullptr);
    if (utf == nullptr) {
        if (env->ExceptionCheck()) env->ExceptionClear();
        return {};
    }
    std::string result(utf);
    env->ReleaseStringUTFChars(value, utf);
    return result;
}

std::string packageFromSpecializeArgs(
        JNIEnv *env,
        const zygisk::AppSpecializeArgs *args) {
    // app_data_dir identifies the owning package even for package:remote processes.
    std::string dataDir = jstringToString(env, args->app_data_dir);
    while (!dataDir.empty() && dataDir.back() == '/') dataDir.pop_back();

    const size_t slash = dataDir.find_last_of('/');
    if (slash != std::string::npos && slash + 1 < dataDir.size()) {
        std::string packageName = dataDir.substr(slash + 1);
        if (isValidPackageName(packageName)) return packageName;
    }

    // Fallback for providers which do not populate app_data_dir.
    std::string processName = jstringToString(env, args->nice_name);
    const size_t colon = processName.find(':');
    if (colon != std::string::npos) processName.resize(colon);
    return isValidPackageName(processName) ? processName : std::string();
}

bool readSettingsXml(uint32_t userId, std::string *xml) {
    if (xml == nullptr) return false;

    char path[512];
    const int written = std::snprintf(
            path,
            sizeof(path),
            "/data/user_de/%u/%s/%s",
            userId,
            kModulePackage,
            kSettingsFile);
    if (written <= 0 || static_cast<size_t>(written) >= sizeof(path)) return false;

    std::ifstream input(path, std::ios::binary);
    if (!input.good()) return false;

    // A malformed or unexpectedly large preferences file should fail closed.
    input.seekg(0, std::ios::end);
    const std::streamoff size = input.tellg();
    if (size <= 0 || size > 4 * 1024 * 1024) return false;
    input.seekg(0, std::ios::beg);

    xml->assign(std::istreambuf_iterator<char>(input), std::istreambuf_iterator<char>());
    return !xml->empty() && !input.bad();
}

bool readStringPreference(
        const std::string &xml,
        const std::string &key,
        std::string *value) {
    if (value == nullptr) return false;
    const std::string opening = "<string name=\"" + key + "\">";
    const size_t start = xml.find(opening);
    if (start == std::string::npos) return false;
    const size_t valueStart = start + opening.size();
    const size_t end = xml.find("</string>", valueStart);
    if (end == std::string::npos) return false;
    *value = xml.substr(valueStart, end - valueStart);
    return true;
}

bool readBooleanPreference(
        const std::string &xml,
        const std::string &key,
        bool defaultValue) {
    const std::string nameAttribute = "name=\"" + key + "\"";
    size_t position = xml.find(nameAttribute);
    while (position != std::string::npos) {
        const size_t tagStart = xml.rfind('<', position);
        const size_t previousTagEnd = position == 0
                ? std::string::npos
                : xml.rfind('>', position);
        if (tagStart != std::string::npos
                && (previousTagEnd == std::string::npos || tagStart > previousTagEnd)) {
            const size_t tagEnd = xml.find('>', position);
            if (tagEnd == std::string::npos) return defaultValue;
            const std::string tag = xml.substr(tagStart, tagEnd - tagStart + 1);
            if (tag.compare(0, 9, "<boolean ") == 0) {
                if (tag.find("value=\"true\"") != std::string::npos) return true;
                if (tag.find("value=\"false\"") != std::string::npos) return false;
                return defaultValue;
            }
        }
        position = xml.find(nameAttribute, position + nameAttribute.size());
    }
    return defaultValue;
}

bool isSelectedByPolicy(
        uint32_t userId,
        const std::string &packageName,
        bool *valid,
        bool *urlFilterEnabled) {
    if (valid != nullptr) *valid = false;
    if (urlFilterEnabled != nullptr) *urlFilterEnabled = false;
    std::string xml;
    if (!readSettingsXml(userId, &xml)) return false;

    std::string mode;
    if (!readStringPreference(xml, "mode", &mode)) {
        // Match SharedPreferences.getString(KEY_MODE, VALUE_MODE_BLACKLIST).
        mode = "blacklist";
    }

    bool selected = false;
    if (mode == "auto") {
        selected = true; // Existing ReMinMinGuard Auto mode enables every application.
    } else if (mode == "blacklist") {
        selected = readBooleanPreference(xml, packageName, false);
    } else if (mode == "whitelist") {
        // Match Main.isEnabled(): checked whitelist entries are allowed to show ads.
        selected = !readBooleanPreference(xml, packageName + "_whitelist", false);
    } else {
        // Unknown/missing mode is not safe to interpret as Auto.
        return false;
    }

    if (valid != nullptr) *valid = true;
    if (urlFilterEnabled != nullptr) {
        *urlFilterEnabled = selected
                && readBooleanPreference(xml, packageName + "_url", false);
    }
    return selected;
}

void companionHandler(int client) {
    PolicyRequest request{};
    PolicyResponse response{};

    if (!readFully(client, &request, sizeof(request))) {
        close(client);
        return;
    }

    response.magic = kResponseMagic;
    if (request.magic == kRequestMagic
            && request.packageLength > 0
            && request.packageLength < kMaxPackageName) {
        request.packageName[kMaxPackageName - 1] = '\0';
        const std::string packageName(request.packageName, request.packageLength);
        if (isValidPackageName(packageName)) {
            bool policyValid = false;
            bool urlFilterEnabled = false;
            const bool selected = isSelectedByPolicy(
                    request.userId, packageName, &policyValid, &urlFilterEnabled);
            response.selected = selected ? 1 : 0;
            response.status = policyValid ? 0 : 1;
            response.reserved = urlFilterEnabled ? 1U : 0U;
        } else {
            response.status = 1;
        }
    } else {
        response.status = 1;
    }

    writeFully(client, &response, sizeof(response));
    close(client);
}

bool querySelection(
        zygisk::Api *api,
        uint32_t userId,
        const std::string &packageName,
        bool *selected,
        bool *policyValid,
        bool *urlFilterEnabled) {
    if (selected != nullptr) *selected = false;
    if (policyValid != nullptr) *policyValid = false;
    if (urlFilterEnabled != nullptr) *urlFilterEnabled = false;
    if (api == nullptr || !isValidPackageName(packageName)) return false;

    const int socket = api->connectCompanion();
    if (socket < 0) return false;

    PolicyRequest request{};
    request.magic = kRequestMagic;
    request.userId = userId;
    request.packageLength = static_cast<uint32_t>(packageName.size());
    std::memcpy(request.packageName, packageName.data(), packageName.size());

    PolicyResponse response{};
    const bool sent = writeFully(socket, &request, sizeof(request));
    const bool received = sent && readFully(socket, &response, sizeof(response));
    close(socket);

    if (!received || response.magic != kResponseMagic) return false;
    if (selected != nullptr) *selected = response.selected == 1;
    if (policyValid != nullptr) *policyValid = response.status == 0;
    if (urlFilterEnabled != nullptr) *urlFilterEnabled = (response.reserved & 1U) != 0;
    return response.status == 0;
}

class ReMinMinGuardZygiskBackend final : public zygisk::ModuleBase {
public:
    void onLoad(zygisk::Api *api, JNIEnv *env) override {
        api_ = api;
        env_ = env;
        RMMG_LOGI("event=module_loaded pid=%d", getpid());
    }

    void preAppSpecialize(zygisk::AppSpecializeArgs *args) override {
        selected_ = false;
        decisionValid_ = false;
        urlFilterEnabled_ = false;
        if (args == nullptr || api_ == nullptr || env_ == nullptr) {
            requestUnload("missing_specialize_context");
            return;
        }

        const std::string processName = jstringToString(env_, args->nice_name);
        const std::string packageName = packageFromSpecializeArgs(env_, args);
        RMMG_LOGI(
                "event=preAppSpecialize process=%s package=%s uid=%d",
                processName.empty() ? "<unknown>" : processName.c_str(),
                packageName.empty() ? "<unknown>" : packageName.c_str(),
                args->uid);

        if (!isValidPackageName(packageName) || packageName == kModulePackage) {
            selectedPackage_ = packageName;
            requestUnload("unknown_or_self_package");
            return;
        }

        // Android assigns each user a 100000-wide UID range.
        const uint32_t userId = static_cast<uint32_t>(args->uid) / 100000U;
        bool policyValid = false;
        bool selected = false;
        bool urlFilterEnabled = false;
        const bool querySucceeded = querySelection(
                api_, userId, packageName, &selected, &policyValid, &urlFilterEnabled);

        if (!querySucceeded || !policyValid) {
            requestUnload("policy_unavailable_fail_closed");
            RMMG_LOGW(
                    "event=policy_error process=%s package=%s uid=%d reason=policy_unavailable",
                    processName.empty() ? "<unknown>" : processName.c_str(),
                    packageName.c_str(),
                    args->uid);
            return;
        }

        decisionValid_ = true;
        selected_ = selected;
        urlFilterEnabled_ = selected && urlFilterEnabled;
        selectedPackage_ = packageName;
        if (!selected_) {
            requestUnload("not_selected_by_mode");
            RMMG_LOGI("event=policy_decision package=%s selected=0 action=dlclose", packageName.c_str());
        } else {
            RMMG_LOGI("event=policy_decision package=%s selected=1 url_filter=%d action=keep_loaded",
                    packageName.c_str(), urlFilterEnabled_ ? 1 : 0);
        }
    }

    void postAppSpecialize(const zygisk::AppSpecializeArgs *args) override {
        if (args == nullptr) return;
        const std::string processName = jstringToString(env_, args->nice_name);
        RMMG_LOGI(
                "event=postAppSpecialize process=%s package=%s selected=%d policy_valid=%d",
                processName.empty() ? "<unknown>" : processName.c_str(),
                selectedPackage_.empty() ? "<unknown>" : selectedPackage_.c_str(),
                selected_ ? 1 : 0,
                decisionValid_ ? 1 : 0);

        if (!selected_ || !decisionValid_) return;

#if defined(REMINMINGUARD_ENABLE_LSPLANT)
        RMMG_LOGI("event=lsplant_init_start process=%s package=%s",
                processName.empty() ? "<unknown>" : processName.c_str(),
                selectedPackage_.c_str());
        const bool initialized = initializeLsPlant(env_);
        RMMG_LOGI("event=lsplant_init process=%s package=%s success=%d",
                processName.empty() ? "<unknown>" : processName.c_str(),
                selectedPackage_.c_str(),
                initialized ? 1 : 0);
        if (initialized) {
            const bool activityWorkerStarted =
                    startActivityBlocking(env_, selectedPackage_.c_str());
            RMMG_LOGI("event=activity_hook_worker_requested package=%s success=%d",
                    selectedPackage_.c_str(), activityWorkerStarted ? 1 : 0);
        }
        if (initialized && selectedPackage_ == "com.reminminguard.hooktest") {
            const bool workerStarted = startJavaHookTest(env_, selectedPackage_.c_str());
            RMMG_LOGI("event=hook_test_worker_requested package=%s success=%d",
                    selectedPackage_.c_str(), workerStarted ? 1 : 0);
        }
        if (initialized) {
            const bool apiWorkerStarted = startApiBlocking(env_, selectedPackage_.c_str());
            RMMG_LOGI("event=api_blocking_worker_requested package=%s success=%d",
                    selectedPackage_.c_str(), apiWorkerStarted ? 1 : 0);
        }
        if (initialized) {
            const bool nameWorkerStarted = startNameBlocking(env_, selectedPackage_.c_str());
            RMMG_LOGI("event=name_blocking_worker_requested package=%s success=%d",
                    selectedPackage_.c_str(), nameWorkerStarted ? 1 : 0);
        }
        if (initialized) {
            // The shared WebView hook worker also implements the legacy Og
            // AdWebView receiver rule. It is started for all selected apps, but
            // installs WebView methods only when URL filtering or Og is present.
            const bool workerStarted = startWebViewUrlFilter(
                    env_, selectedPackage_.c_str(), urlFilterEnabled_);
            RMMG_LOGI("event=webview_hook_worker_requested package=%s url_filter=%d success=%d",
                    selectedPackage_.c_str(), urlFilterEnabled_ ? 1 : 0,
                    workerStarted ? 1 : 0);
        }
#else
        RMMG_LOGI("event=lsplant_init_skipped reason=non_debug_build");
#endif
    }

private:
    void requestUnload(const char *reason) {
        if (api_ != nullptr) {
            api_->setOption(zygisk::DLCLOSE_MODULE_LIBRARY);
        }
        RMMG_LOGI("event=unload_requested reason=%s", reason);
        selected_ = false;
        (void) reason;
    }

    zygisk::Api *api_ = nullptr;
    JNIEnv *env_ = nullptr;
    bool selected_ = false;
    bool decisionValid_ = false;
    bool urlFilterEnabled_ = false;
    std::string selectedPackage_;
};

} // namespace

REGISTER_ZYGISK_MODULE(ReMinMinGuardZygiskBackend)
REGISTER_ZYGISK_COMPANION(companionHandler)
