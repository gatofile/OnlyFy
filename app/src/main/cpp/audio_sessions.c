// Tells the equalizer which sound streams are OnlyFy's own.
//
// GeckoView plays through AAudio in this process and does not say in which audio session. Android leaves
// the session of such a stream unnamed unless it is asked for before the stream opens. GeckoView looks up
// AAudio's functions by name with dlsym. This gives it an "open" that asks for a session first and a
// "close" that forgets it. Nothing else changes, and nothing is done if anything looks unusual.
#include <dlfcn.h>
#include <jni.h>
#include <link.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

#define MOST_STREAMS 16
#define SESSION_NONE (-1)
#define SESSION_ALLOCATE 0

static int32_t (*real_open)(void *, void **);
static int32_t (*real_close)(void *);
static void (*ask_session)(void *, int32_t);
static int32_t (*read_session)(void *);

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct { void *stream; int32_t session; } streams[MOST_STREAMS];

static JavaVM *vm;
static jclass owner;
static jmethodID changed;

static void tell_java(void) {
    JNIEnv *env;
    int attached = 0;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) {
        if ((*vm)->AttachCurrentThread(vm, &env, NULL) != JNI_OK) return;
        attached = 1;
    }
    if (!(*env)->ExceptionCheck(env)) {
        (*env)->CallStaticVoidMethod(env, owner, changed);
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    }
    if (attached) (*vm)->DetachCurrentThread(vm);
}

static int32_t open_stream(void *builder, void **stream) {
    ask_session(builder, SESSION_ALLOCATE);
    int32_t result = real_open(builder, stream);
    if (result != 0) {
        // Sound matters more than the equalizer.
        ask_session(builder, SESSION_NONE);
        return real_open(builder, stream);
    }
    int32_t session = read_session(*stream);
    int kept = 0;
    if (session > 0) {
        pthread_mutex_lock(&lock);
        for (int i = 0; i < MOST_STREAMS && !kept; i++) if (!streams[i].stream) {
            streams[i].stream = *stream;
            streams[i].session = session;
            kept = 1;
        }
        pthread_mutex_unlock(&lock);
    }
    if (kept) tell_java();
    return result;
}

static int32_t close_stream(void *stream) {
    int known = 0;
    pthread_mutex_lock(&lock);
    for (int i = 0; i < MOST_STREAMS; i++) if (stream && streams[i].stream == stream) {
        streams[i].stream = NULL;
        known = 1;
    }
    pthread_mutex_unlock(&lock);
    int32_t result = real_close(stream);
    if (known) tell_java();
    return result;
}

static void *find_function(void *library, const char *name) {
    if (name && !strcmp(name, "AAudioStreamBuilder_openStream")) {
        void *found = dlsym(library, name);
        void *closes = dlsym(library, "AAudioStream_close");
        // Android 9 and later.
        void *asks = dlsym(library, "AAudioStreamBuilder_setSessionId");
        void *reads = dlsym(library, "AAudioStream_getSessionId");
        if (!found || !closes || !asks || !reads) return found;
        real_open = (int32_t (*)(void *, void **))found;
        real_close = (int32_t (*)(void *))closes;
        ask_session = (void (*)(void *, int32_t))asks;
        read_session = (int32_t (*)(void *))reads;
        return (void *)open_stream;
    }
    if (name && !strcmp(name, "AAudioStream_close")) {
        void *found = dlsym(library, name);
        if (!found) return NULL;
        real_close = (int32_t (*)(void *))found;
        return (void *)close_stream;
    }
    // The linker looks at who asks, so GeckoView must stay the caller.
    __attribute__((musttail)) return dlsym(library, name);
}

/** 1 when GeckoView's library now asks find_function. */
static int visit(struct dl_phdr_info *info, size_t size, void *unused) {
    (void)size; (void)unused;
    static const char wanted[] = "/libxul.so";
    size_t length = info->dlpi_name ? strlen(info->dlpi_name) : 0;
    if (length < sizeof wanted - 1 || strcmp(info->dlpi_name + length - (sizeof wanted - 1), wanted)) return 0;
    const ElfW(Dyn) *dynamic = NULL;
    uintptr_t locked = 0, locked_end = 0;
    for (int i = 0; i < info->dlpi_phnum; i++) {
        const ElfW(Phdr) *part = &info->dlpi_phdr[i];
        if (part->p_type == PT_DYNAMIC) dynamic = (const ElfW(Dyn) *)(info->dlpi_addr + part->p_vaddr);
        if (part->p_type == PT_GNU_RELRO) {
            locked = info->dlpi_addr + part->p_vaddr;
            locked_end = locked + part->p_memsz;
        }
    }
    if (!dynamic) return 0;
    uintptr_t table = 0;
    size_t bytes = 0, each = 0;
    const ElfW(Sym) *symbols = NULL;
    const char *names = NULL;
    for (const ElfW(Dyn) *entry = dynamic; entry->d_tag != DT_NULL; entry++) switch (entry->d_tag) {
        case DT_JMPREL: table = info->dlpi_addr + entry->d_un.d_ptr; break;
        case DT_PLTRELSZ: bytes = entry->d_un.d_val; break;
        case DT_PLTREL: each = entry->d_un.d_val == DT_RELA ? sizeof(ElfW(Rela)) : sizeof(ElfW(Rel)); break;
        case DT_SYMTAB: symbols = (const ElfW(Sym) *)(info->dlpi_addr + entry->d_un.d_ptr); break;
        case DT_STRTAB: names = (const char *)(info->dlpi_addr + entry->d_un.d_ptr); break;
        default: break;
    }
    if (!table || !each || !symbols || !names) return 0;
    for (size_t at = 0; at + each <= bytes; at += each) {
        // Rel and Rela begin the same.
        const ElfW(Rel) *link = (const ElfW(Rel) *)(table + at);
#ifdef __LP64__
        size_t symbol = ELF64_R_SYM(link->r_info);
#else
        size_t symbol = ELF32_R_SYM(link->r_info);
#endif
        if (strcmp(names + symbols[symbol].st_name, "dlsym")) continue;
        void **place = (void **)(info->dlpi_addr + link->r_offset);
        if (*place == (void *)find_function) return 1;
        if (*place != (void *)dlsym) return 0;
        uintptr_t page_size = (uintptr_t)sysconf(_SC_PAGESIZE), page = (uintptr_t)place & ~(page_size - 1);
        if (mprotect((void *)page, page_size, PROT_READ | PROT_WRITE)) return 0;
        __atomic_store_n(place, (void *)find_function, __ATOMIC_RELEASE);
        if ((uintptr_t)place >= locked && (uintptr_t)place < locked_end) mprotect((void *)page, page_size, PROT_READ);
        return 1;
    }
    return 0;
}

JNIEXPORT jboolean JNICALL Java_app_onlyfy_AudioSessions_watch(JNIEnv *env, jclass type) {
    (void)env; (void)type;
    return dl_iterate_phdr(visit, NULL) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jintArray JNICALL Java_app_onlyfy_AudioSessions_sessions(JNIEnv *env, jclass type) {
    (void)type;
    jint found[MOST_STREAMS];
    int count = 0;
    pthread_mutex_lock(&lock);
    for (int i = 0; i < MOST_STREAMS; i++) if (streams[i].stream) found[count++] = streams[i].session;
    pthread_mutex_unlock(&lock);
    jintArray result = (*env)->NewIntArray(env, count);
    if (result) (*env)->SetIntArrayRegion(env, result, 0, count, found);
    return result;
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *running, void *unused) {
    (void)unused;
    JNIEnv *env;
    vm = running;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    jclass found = (*env)->FindClass(env, "app/onlyfy/AudioSessions");
    if (!found) return JNI_ERR;
    owner = (*env)->NewGlobalRef(env, found);
    changed = (*env)->GetStaticMethodID(env, found, "changed", "()V");
    return owner && changed ? JNI_VERSION_1_6 : JNI_ERR;
}
