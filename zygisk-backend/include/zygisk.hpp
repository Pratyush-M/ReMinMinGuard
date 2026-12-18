// ReMinMinGuard backend's minimal public Zygisk API v2 declaration.
// The ABI layout and function order match the public Zygisk API v2 header.
#pragma once

#include <jni.h>
#include <cstdint>

#define ZYGISK_API_VERSION 2

namespace zygisk {

struct Api;
struct AppSpecializeArgs;
struct ServerSpecializeArgs;

class ModuleBase {
public:
    virtual void onLoad([[maybe_unused]] Api *api, [[maybe_unused]] JNIEnv *env) {}
    virtual void preAppSpecialize([[maybe_unused]] AppSpecializeArgs *args) {}
    virtual void postAppSpecialize([[maybe_unused]] const AppSpecializeArgs *args) {}
    virtual void preServerSpecialize([[maybe_unused]] ServerSpecializeArgs *args) {}
    virtual void postServerSpecialize([[maybe_unused]] const ServerSpecializeArgs *args) {}
};

struct AppSpecializeArgs {
    jint &uid;
    jint &gid;
    jintArray &gids;
    jint &runtime_flags;
    jint &mount_external;
    jstring &se_info;
    jstring &nice_name;
    jstring &instruction_set;
    jstring &app_data_dir;
    jboolean *const is_child_zygote;
    jboolean *const is_top_app;
    jobjectArray *const pkg_data_info_list;
    jobjectArray *const whitelisted_data_info_list;
    jboolean *const mount_data_dirs;
    jboolean *const mount_storage_dirs;
    AppSpecializeArgs() = delete;
};

struct ServerSpecializeArgs {
    jint &uid;
    jint &gid;
    jintArray &gids;
    jint &runtime_flags;
    jlong &permitted_capabilities;
    jlong &effective_capabilities;
    ServerSpecializeArgs() = delete;
};

enum Option : int {
    FORCE_DENYLIST_UNMOUNT = 0,
    // Zygisk unloads this module after the post-specialization callback.
    // Only use when this module has not installed hooks in the process.
    DLCLOSE_MODULE_LIBRARY = 1,
};

namespace internal {
struct api_table;
template <class T>
void entry_impl(api_table *table, JNIEnv *env);
}

struct Api {
    int connectCompanion();
    void setOption(Option opt);

    // Internal API table pointer. Kept public so entry_impl can initialize it;
    // the structure layout is identical to the public Zygisk API v2 header.
    internal::api_table *impl = nullptr;
};

namespace internal {

struct module_abi {
    long api_version;
    ModuleBase *_this;
    void (*preAppSpecialize)(ModuleBase *, AppSpecializeArgs *);
    void (*postAppSpecialize)(ModuleBase *, const AppSpecializeArgs *);
    void (*preServerSpecialize)(ModuleBase *, ServerSpecializeArgs *);
    void (*postServerSpecialize)(ModuleBase *, const ServerSpecializeArgs *);

    explicit module_abi(ModuleBase *module)
        : api_version(ZYGISK_API_VERSION), _this(module) {
        preAppSpecialize = [](auto self, auto args) { self->preAppSpecialize(args); };
        postAppSpecialize = [](auto self, auto args) { self->postAppSpecialize(args); };
        preServerSpecialize = [](auto self, auto args) { self->preServerSpecialize(args); };
        postServerSpecialize = [](auto self, auto args) { self->postServerSpecialize(args); };
    }
};

// Keep the function-pointer order aligned with the public Zygisk API v2 table.
struct api_table {
    void *_this;
    bool (*registerModule)(api_table *, module_abi *);
    void (*hookJniNativeMethods)(JNIEnv *, const char *, JNINativeMethod *, int);
    void (*pltHookRegister)(const char *, const char *, void *, void **);
    void (*pltHookExclude)(const char *, const char *);
    bool (*pltHookCommit)();
    int (*connectCompanion)(void *);
    void (*setOption)(void *, Option);
    int (*getModuleDir)(void *);
    uint32_t (*getFlags)(void *);
};

template <class T>
void entry_impl(api_table *table, JNIEnv *env) {
    static Api api;
    api.impl = table;
    static T module;
    static module_abi abi(&module);
    if (table == nullptr || table->registerModule == nullptr) return;
    if (!table->registerModule(table, &abi)) return;
    module.onLoad(&api, env);
}

} // namespace internal

inline int Api::connectCompanion() {
    return impl != nullptr && impl->connectCompanion != nullptr
            ? impl->connectCompanion(impl->_this)
            : -1;
}

inline void Api::setOption(Option opt) {
    if (impl != nullptr && impl->setOption != nullptr) {
        impl->setOption(impl->_this, opt);
    }
}

} // namespace zygisk

#define REGISTER_ZYGISK_MODULE(clazz) \
    extern "C" __attribute__((visibility("default"))) \
    void zygisk_module_entry(zygisk::internal::api_table *table, JNIEnv *env) { \
        zygisk::internal::entry_impl<clazz>(table, env); \
    }

#define REGISTER_ZYGISK_COMPANION(func) \
    extern "C" __attribute__((visibility("default"))) \
    void zygisk_companion_entry(int client) { func(client); }
