#include <jni.h>
#include <libproc.h>
#include <sys/resource.h>
#include <time.h>
#include <mach/mach_time.h>
#include <unistd.h>
#include <errno.h>
#include <stdio.h>

// Public Darwin process accounting API. No privileged PMU configuration.
JNIEXPORT jlongArray JNICALL Java_lab_CounterProbe_snapshot(JNIEnv *env, jclass cls) {
    (void)cls;
    struct rusage_info_v4 usage = {0};
    struct timespec thread_time;
    mach_timebase_info_data_t timebase;
    if (proc_pid_rusage(getpid(), RUSAGE_INFO_V4, (rusage_info_t *)&usage) != 0 ||
        clock_gettime(CLOCK_THREAD_CPUTIME_ID, &thread_time) != 0 ||
        mach_timebase_info(&timebase) != KERN_SUCCESS || timebase.denom == 0) {
        char message[128];
        snprintf(message, sizeof(message), "Counter snapshot failed: errno=%d", errno);
        jclass exception = (*env)->FindClass(env, "java/lang/IllegalStateException");
        if (exception) (*env)->ThrowNew(env, exception, message);
        return NULL;
    }
    jlong data[] = {
        (jlong)usage.ri_cycles, (jlong)usage.ri_instructions,
        // Darwin process CPU times are Mach absolute-time ticks.
        (jlong)((__uint128_t)usage.ri_user_time * timebase.numer / timebase.denom),
        (jlong)((__uint128_t)usage.ri_system_time * timebase.numer / timebase.denom),
        (jlong)thread_time.tv_sec * 1000000000LL + thread_time.tv_nsec,
        (jlong)usage.ri_phys_footprint, (jlong)usage.ri_resident_size,
        (jlong)usage.ri_pageins
    };
    jlongArray out = (*env)->NewLongArray(env, sizeof(data)/sizeof(data[0]));
    if (out) (*env)->SetLongArrayRegion(env, out, 0, sizeof(data)/sizeof(data[0]), data);
    return out;
}
