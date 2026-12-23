/* Minimal bounded JNI transport for NativeActivity. No app-specific logic. */
#include <android/native_activity.h>
#include <jni.h>
#include <stdint.h>
#include <stdbool.h>
#include <stddef.h>
#define MAX_REQUEST 4096u
#define MAX_EVENT 524288u
static ANativeActivity *bound;
static jmethodID request_mid, poll_mid;
static bool clear_exception(JNIEnv *env) {
    if (!env || !(*env)->ExceptionCheck(env)) return false;
    (*env)->ExceptionClear(env);
    return true;
}
void blood_bridge_bind(ANativeActivity *activity) {
    bound=NULL; request_mid=NULL; poll_mid=NULL;
    if (!activity || !activity->env || !activity->clazz) return;
    JNIEnv *env=activity->env;
    jclass cls=(*env)->GetObjectClass(env,activity->clazz);
    if (!cls || clear_exception(env)) return;
    jmethodID req=(*env)->GetMethodID(env,cls,"request","(I[B)V");
    if (clear_exception(env)||!req){(*env)->DeleteLocalRef(env,cls);return;}
    jmethodID poll=(*env)->GetMethodID(env,cls,"poll","()[B");
    bool error=clear_exception(env);
    (*env)->DeleteLocalRef(env,cls);
    if(error||!poll)return;
    request_mid=req;poll_mid=poll;bound=activity;
}
void blood_bridge_unbind(ANativeActivity *activity) {
    if (bound==activity){bound=NULL;request_mid=NULL;poll_mid=NULL;}
}
ANativeActivity *blood_bridge_activity(void) { return bound; }
static JNIEnv *get_env(void) {
    if(!bound || !bound->vm) return NULL;
    JNIEnv *env=NULL;
    return (*bound->vm)->GetEnv(bound->vm,(void**)&env,JNI_VERSION_1_6)==JNI_OK ? env : NULL;
}
int32_t blood_bridge_request(uint32_t op,const uint8_t *payload,size_t length) {
    if(op==0 || op>INT32_MAX || length>MAX_REQUEST || (!payload&&length))return -1;
    JNIEnv *env=get_env();
    if(!env||!request_mid)return -1;
    jbyteArray a=(*env)->NewByteArray(env,(jsize)length);
    if(clear_exception(env)||!a)return -1;
    if(length)(*env)->SetByteArrayRegion(env,a,0,(jsize)length,(const jbyte*)payload);
    if(clear_exception(env)){(*env)->DeleteLocalRef(env,a);return -1;}
    (*env)->CallVoidMethod(env,bound->clazz,request_mid,(jint)op,a);
    bool error=clear_exception(env);
    (*env)->DeleteLocalRef(env,a);
    return error?-1:1;
}
int32_t blood_bridge_poll(uint8_t *output,size_t capacity) {
    if(!output||capacity<MAX_EVENT)return -2;
    JNIEnv *env=get_env();
    if(!env||!poll_mid)return -1;
    jbyteArray a=(jbyteArray)(*env)->CallObjectMethod(env,bound->clazz,poll_mid);
    if(clear_exception(env))return -1;
    if(!a)return 0;
    jsize n=(*env)->GetArrayLength(env,a);
    if(clear_exception(env)||n<0){(*env)->DeleteLocalRef(env,a);return -1;}
    if((size_t)n>MAX_EVENT){(*env)->DeleteLocalRef(env,a);return -2;}
    if(n)(*env)->GetByteArrayRegion(env,a,0,n,(jbyte*)output);
    bool error=clear_exception(env);
    // The adapter owns this returned array. Best-effort wipe it before release.
    jbyte zero[4096]={0};
    for(jsize off=0;off<n;){
        jsize take=(n-off)>(jsize)sizeof(zero)?(jsize)sizeof(zero):n-off;
        (*env)->SetByteArrayRegion(env,a,off,take,zero);
        if(clear_exception(env)){error=true;break;}
        off+=take;
    }
    (*env)->DeleteLocalRef(env,a);
    return error?-1:(int32_t)n;
}
