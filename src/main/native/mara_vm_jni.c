// JNI bridge wrapping the unmodified C99 MaraVM firmware (mara_vm.c)
// for 1:1 native-speed simulation inside MaraFlow.

#include "mara_vm.h"
#include <jni.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#define SIM_MAX_DIO 32U
#define SIM_MAX_AI  8U
#define SIM_MAX_AO  8U
#define SIM_MAX_PWM 32U

typedef struct {
    VmInstance_t vm;
    uint8_t      di[SIM_MAX_DIO];
    uint8_t      doOut[SIM_MAX_DIO];
    int32_t      ai[SIM_MAX_AI];
    int32_t      ao[SIM_MAX_AO];
    float        pwmFreq[SIM_MAX_PWM];
    float        pwmDuty[SIM_MAX_PWM];
    int64_t      stepperPos[VM_MAX_STEPPER_AXES];
    int64_t      encCount[4];
} NativeVmCtx_t;

// Thread-local active context pointer so the C99 VmHalVtable_t callbacks
// can access virtual I/O without modifying mara_vm.h's hardware-agnostic signature.
static _Thread_local NativeVmCtx_t *g_tls_ctx = NULL;

static uint8_t sim_di_read(uint16_t channel)
{
    if (g_tls_ctx == NULL || channel >= SIM_MAX_DIO) {
        return 0U;
    }
    return g_tls_ctx->di[channel];
}

static void sim_do_write(uint16_t channel, uint8_t val)
{
    if (g_tls_ctx == NULL || channel >= SIM_MAX_DIO) {
        return;
    }
    g_tls_ctx->doOut[channel] = (val != 0U) ? 1U : 0U;
}

static int32_t sim_ai_read(uint16_t channel)
{
    if (g_tls_ctx == NULL || channel >= SIM_MAX_AI) {
        return 0;
    }
    return g_tls_ctx->ai[channel];
}

static void sim_ao_write(uint16_t channel, int32_t val)
{
    if (g_tls_ctx == NULL || channel >= SIM_MAX_AO) {
        return;
    }
    g_tls_ctx->ao[channel] = val;
}

static uint8_t sim_pwm_set(uint16_t channel, uint8_t modeFlags, float freqHz, float dutyPct, uint8_t enabled)
{
    static const uint8_t kLegacyPwmToDio[8] = {4U, 5U, 6U, 7U, 9U, 10U, 11U, 12U};
    if (g_tls_ctx == NULL) {
        return 0U;
    }
    uint16_t dioNum = channel;
    if ((modeFlags & VM_PWM_FLAG_DIRECT_DIO) == 0U && channel < 8U) {
        dioNum = kLegacyPwmToDio[channel];
    }
    if (dioNum >= SIM_MAX_PWM) {
        return 0U;
    }
    if (enabled == 0U || freqHz <= 0.0f) {
        g_tls_ctx->pwmFreq[dioNum] = 0.0f;
        g_tls_ctx->pwmDuty[dioNum] = 0.0f;
        return 0U;
    }
    float clamped = dutyPct;
    if (clamped < 0.0f)        { clamped = 0.0f; }
    else if (clamped > 100.0f) { clamped = 100.0f; }
    g_tls_ctx->pwmFreq[dioNum] = freqHz;
    g_tls_ctx->pwmDuty[dioNum] = clamped;
    return (clamped > 0.0f) ? 1U : 0U;
}

static int32_t sim_comm_exec(uint8_t busType, uint16_t descId, int64_t txVal, int64_t *p_rxVal, int32_t *p_err)
{
    (void)descId;
    (void)txVal;
    if (busType == VM_COMM_TMP75 || busType == VM_COMM_DS18B20) {
        float simTemp = (busType == VM_COMM_TMP75) ? 25.0f : 22.5f;
        uint32_t fBits = 0U;
        memcpy(&fBits, &simTemp, sizeof(fBits));
        if (p_rxVal != NULL) { *p_rxVal = (int64_t)(uint64_t)fBits; }
        if (p_err != NULL)   { *p_err = 0; }
        return 0;
    }
    if (busType == VM_COMM_CH455G) {
        if (p_rxVal != NULL) { *p_rxVal = 0; }
        if (p_err != NULL)   { *p_err = 0; }
        return 0;
    }
    if (busType == VM_COMM_BME280) {
        int16_t  t_x100 = 2450;
        uint16_t h_x100 = 4800U;
        uint32_t p_pa   = 101325U;
        uint64_t packed = ((uint64_t)(uint16_t)t_x100) | ((uint64_t)h_x100 << 16U) | ((uint64_t)p_pa << 32U);
        if (p_rxVal != NULL) { *p_rxVal = (int64_t)packed; }
        if (p_err != NULL)   { *p_err = 0; }
        return 0;
    }
    if (busType == VM_COMM_SHT40) {
        int16_t  t_x100 = 2450;
        uint16_t h_x100 = 4800U;
        uint64_t packed = ((uint64_t)(uint16_t)t_x100) | ((uint64_t)h_x100 << 16U);
        if (p_rxVal != NULL) { *p_rxVal = (int64_t)packed; }
        if (p_err != NULL)   { *p_err = 0; }
        return 0;
    }
    if (busType == VM_COMM_REST_GET || busType == VM_COMM_REST_POST) {
        uint64_t packed = ((uint64_t)200U << 32U) | ((uint64_t)1U << 48U);
        if (p_rxVal != NULL) { *p_rxVal = (int64_t)packed; }
        if (p_err != NULL)   { *p_err = 0; }
        return 0;
    }
    if (p_err != NULL) { *p_err = 1; }
    return -1;
}

static bool sim_stepper_update(uint8_t axisIdx, uint8_t kind, uint8_t subMode, uint8_t ctrlMode,
                               uint8_t enabled, uint8_t run, uint8_t dir, uint8_t hold, uint8_t rst,
                               int64_t target, float speedHz, float accelHz2,
                               const uint8_t *p_pins5,
                               int64_t *p_pos, uint8_t *p_busy, uint8_t *p_done, uint8_t *p_err)
{
    (void)kind; (void)subMode; (void)hold; (void)accelHz2; (void)p_pins5;
    if (g_tls_ctx == NULL || axisIdx >= VM_MAX_STEPPER_AXES) {
        if (p_err != NULL) { *p_err = 1U; }
        return false;
    }
    if (rst != 0U) { g_tls_ctx->stepperPos[axisIdx] = 0; }
    uint8_t bsy = 0U, dn = 0U;
    if (enabled != 0U && run != 0U && speedHz > 0.0f) {
        if (ctrlMode == 1U) {
            g_tls_ctx->stepperPos[axisIdx] = target;
            dn = 1U;
        } else if (ctrlMode == 2U) {
            g_tls_ctx->stepperPos[axisIdx] += (dir != 0U) ? -1 : 1;
            bsy = 1U;
        } else {
            g_tls_ctx->stepperPos[axisIdx] += (dir != 0U) ? -target : target;
            dn = 1U;
        }
    }
    if (p_pos  != NULL) { *p_pos  = g_tls_ctx->stepperPos[axisIdx]; }
    if (p_busy != NULL) { *p_busy = bsy; }
    if (p_done != NULL) { *p_done = dn; }
    if (p_err  != NULL) { *p_err  = 0U; }
    return true;
}

static bool sim_encoder_poll(uint8_t encIdx, uint8_t mode, uint16_t pinA, uint16_t pinB,
                             uint8_t rst, int64_t *p_cnt, int32_t *p_vel)
{
    (void)mode; (void)pinA; (void)pinB;
    if (g_tls_ctx == NULL || encIdx >= 4U) {
        return false;
    }
    if (rst != 0U) { g_tls_ctx->encCount[encIdx] = 0; }
    if (p_cnt != NULL) { *p_cnt = g_tls_ctx->encCount[encIdx]; }
    if (p_vel != NULL) { *p_vel = 0; }
    return true;
}

static int64_t sim_rtc_unix_sec(void)
{
    return (int64_t)time(NULL);
}

static bool sim_get_sys_info(uint8_t *p_ethUp, uint8_t *p_stationId, uint32_t *p_uptimeMs)
{
    if (p_ethUp != NULL)     { *p_ethUp     = 1U; }
    if (p_stationId != NULL) { *p_stationId = 1U; }
    if (p_uptimeMs != NULL)  { *p_uptimeMs  = 0U; }
    return true;
}

static bool sim_rtc_set_unix_sec(int64_t unixSec)
{
    (void)unixSec;
    return true;
}

static bool sim_set_station_id(uint8_t stationId)
{
    return (stationId >= 1U && stationId <= 247U);
}

static int64_t sim_tz_utc_to_local(int64_t utcSec)
{
    time_t t = (time_t)utcSec;
    struct tm localTm;
#if defined(_WIN32)
    if (localtime_s(&localTm, &t) == 0) {
        long tzSec = 0;
        _get_timezone(&tzSec);
        return utcSec - (int64_t)tzSec + ((localTm.tm_isdst > 0) ? 3600 : 0);
    }
    return utcSec;
#else
    if (localtime_r(&t, &localTm) != NULL) {
        return utcSec + (int64_t)localTm.tm_gmtoff;
    }
    return utcSec;
#endif
}

JNIEXPORT jlong JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeCreate(JNIEnv *p_env, jclass cls)
{
    (void)p_env;
    (void)cls;

    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)calloc(1U, sizeof(NativeVmCtx_t));
    if (p_ctx == NULL) {
        return 0;
    }

    VmHalVtable_t hal = {
        .di_read          = sim_di_read,
        .do_write         = sim_do_write,
        .ai_read          = sim_ai_read,
        .ao_write         = sim_ao_write,
        .pwm_set          = sim_pwm_set,
        .time_micros      = NULL,
        .rtc_unix_sec     = sim_rtc_unix_sec,
        .rng_next         = NULL,
        .retentive_write  = NULL,
        .retentive_read   = NULL,
        .comm_exec        = sim_comm_exec,
        .int_capture_poll = NULL,
        .stepper_update   = sim_stepper_update,
        .encoder_poll     = sim_encoder_poll,
        .get_sys_info     = sim_get_sys_info,
        .rtc_set_unix_sec = sim_rtc_set_unix_sec,
        .set_station_id   = sim_set_station_id,
        .system_cmd       = NULL,
        .tz_utc_to_local  = sim_tz_utc_to_local
    };

    VM_Init(&p_ctx->vm, &hal);
    return (jlong)(uintptr_t)p_ctx;
}

JNIEXPORT void JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeDestroy(JNIEnv *p_env, jclass cls, jlong handle)
{
    (void)p_env;
    (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    if (p_ctx != NULL) {
        free(p_ctx);
    }
}

JNIEXPORT jint JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeLoadImage(JNIEnv *p_env, jclass cls, jlong handle, jbyteArray imageArr)
{
    (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    if (p_ctx == NULL || imageArr == NULL) {
        return (jint)VM_ERR_PARAM;
    }

    jsize len = (*p_env)->GetArrayLength(p_env, imageArr);
    jbyte *p_bytes = (*p_env)->GetByteArrayElements(p_env, imageArr, NULL);
    if (p_bytes == NULL) {
        return (jint)VM_ERR_PARAM;
    }

    VmStatus_t st = VM_LoadImage(&p_ctx->vm, (const uint8_t *)p_bytes, (uint32_t)len);
    (*p_env)->ReleaseByteArrayElements(p_env, imageArr, p_bytes, JNI_ABORT);
    return (jint)st;
}

JNIEXPORT jint JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeReset(JNIEnv *p_env, jclass cls, jlong handle)
{
    (void)p_env;
    (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    return (p_ctx != NULL) ? (jint)VM_Reset(&p_ctx->vm) : (jint)VM_ERR_PARAM;
}

JNIEXPORT jint JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeSetState(JNIEnv *p_env, jclass cls, jlong handle, jint state)
{
    (void)p_env;
    (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    return (p_ctx != NULL) ? (jint)VM_SetState(&p_ctx->vm, (VmRunState_t)state) : (jint)VM_ERR_PARAM;
}

JNIEXPORT jint JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeGetState(JNIEnv *p_env, jclass cls, jlong handle)
{
    (void)p_env;
    (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    return (p_ctx != NULL) ? (jint)VM_GetState(&p_ctx->vm) : (jint)VM_STATE_FAULT;
}

JNIEXPORT jint JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeStepThread(JNIEnv *p_env, jclass cls, jlong handle, jint threadId, jlong dtUs)
{
    (void)p_env;
    (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    if (p_ctx == NULL) {
        return (jint)VM_ERR_PARAM;
    }

    g_tls_ctx = p_ctx;
    VmStatus_t st = VM_StepThread(&p_ctx->vm, (uint8_t)threadId, (uint32_t)dtUs);
    g_tls_ctx = NULL;
    return (jint)st;
}

JNIEXPORT jbyteArray JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeReadSlotRaw(JNIEnv *p_env, jclass cls, jlong handle, jint slotId)
{
    (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    if (p_ctx == NULL) {
        return NULL;
    }

    uint8_t buf[VM_MAX_SLOT_BYTES];
    uint8_t len = VM_ReadSlotRaw(&p_ctx->vm, (uint16_t)slotId, buf);
    jbyteArray out = (*p_env)->NewByteArray(p_env, (jsize)len);
    if (out != NULL && len > 0U) {
        (*p_env)->SetByteArrayRegion(p_env, out, 0, (jsize)len, (const jbyte *)buf);
    }
    return out;
}

JNIEXPORT jint JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeWriteSlotRaw(JNIEnv *p_env, jclass cls, jlong handle, jint slotId, jbyteArray dataArr)
{
    (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    if (p_ctx == NULL || dataArr == NULL) {
        return 0;
    }
    jbyte *p_bytes = (*p_env)->GetByteArrayElements(p_env, dataArr, NULL);
    if (p_bytes == NULL) {
        return 0;
    }
    uint8_t written = VM_WriteSlotRaw(&p_ctx->vm, (uint16_t)slotId, (const uint8_t *)p_bytes);
    (*p_env)->ReleaseByteArrayElements(p_env, dataArr, p_bytes, JNI_ABORT);
    return (jint)written;
}

JNIEXPORT void JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeSetDi(JNIEnv *p_env, jclass cls, jlong handle, jint channel, jboolean val)
{
    (void)p_env; (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    if (p_ctx != NULL && channel >= 0 && (uint32_t)channel < SIM_MAX_DIO) {
        p_ctx->di[channel] = val ? 1U : 0U;
    }
}

JNIEXPORT jboolean JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeGetDo(JNIEnv *p_env, jclass cls, jlong handle, jint channel)
{
    (void)p_env; (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    if (p_ctx != NULL && channel >= 0 && (uint32_t)channel < SIM_MAX_DIO) {
        return (p_ctx->doOut[channel] != 0U) ? JNI_TRUE : JNI_FALSE;
    }
    return JNI_FALSE;
}

JNIEXPORT void JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeSetAi(JNIEnv *p_env, jclass cls, jlong handle, jint channel, jint val)
{
    (void)p_env; (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    if (p_ctx != NULL && channel >= 0 && (uint32_t)channel < SIM_MAX_AI) {
        p_ctx->ai[channel] = (int32_t)val;
    }
}

JNIEXPORT jint JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeGetAo(JNIEnv *p_env, jclass cls, jlong handle, jint channel)
{
    (void)p_env; (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    if (p_ctx != NULL && channel >= 0 && (uint32_t)channel < SIM_MAX_AO) {
        return (jint)p_ctx->ao[channel];
    }
    return 0;
}

JNIEXPORT jfloat JNICALL Java_cz_maramat_vm_NativeMaraVm_nativeGetPwmDuty(JNIEnv *p_env, jclass cls, jlong handle, jint channel)
{
    (void)p_env; (void)cls;
    NativeVmCtx_t *p_ctx = (NativeVmCtx_t *)(uintptr_t)handle;
    if (p_ctx != NULL && channel >= 0 && (uint32_t)channel < SIM_MAX_PWM) {
        return (jfloat)p_ctx->pwmDuty[channel];
    }
    return 0.0f;
}
