#define _GNU_SOURCE
#include <jni.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <stdio.h>
#include <string.h>

static int decode(JNIEnv *env, jbyteArray array, char path[PATH_MAX]) {
    if (array == NULL) return 0;
    jsize n = (*env)->GetArrayLength(env, array);
    if (n <= 1 || n >= PATH_MAX) return 0;
    (*env)->GetByteArrayRegion(env, array, 0, n, (jbyte *)path);
    if ((*env)->ExceptionCheck(env) || path[0] != '/' || memchr(path, 0, (size_t)n)) return 0;
    path[n] = 0;
    return 1;
}

/* Android NDK API 30+. One kernel operation, no fallback to replacing rename. */
JNIEXPORT jint JNICALL Java_local_shield_Vault_moveNew(
        JNIEnv *env, jclass type, jbyteArray source, jbyteArray destination) {
    (void)type;
    char from[PATH_MAX], to[PATH_MAX];
    if (!decode(env, source, from) || !decode(env, destination, to)) return EINVAL;
    if (renameat2(AT_FDCWD, from, AT_FDCWD, to, RENAME_NOREPLACE) == 0) return 0;
    return errno;
}
