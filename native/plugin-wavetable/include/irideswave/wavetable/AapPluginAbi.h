#pragma once

/**
 * AAP v0.12.2 C ABI Compatibility Header.
 *
 * When building on Android with `org.androidaudioplugin:androidaudioplugin:0.12.2` Prefab
 * (IRIDES_USE_SYSTEM_AAP_HEADERS defined), this includes the exact official AAP headers.
 * When building standalone on Windows/Linux/macOS for unit testing, it defines the
 * binary-compatible subset of AAP v0.12.2 C structs (`AndroidAudioPlugin`,
 * `AndroidAudioPluginFactory`, `aap_buffer_t`, `AAPMidiBufferHeader`,
 * `aap_parameters_extension_t`, `aap_state_extension_t`) so the real AAP plugin entry
 * point `GetAndroidAudioPluginFactory()` compiles and executes identically on desktop!
 */

#ifdef IRIDES_USE_SYSTEM_AAP_HEADERS
#include <aap/android-audio-plugin.h>
#include <aap/ext/midi.h>
#include <aap/ext/parameters.h>
#include <aap/ext/state.h>
#include <aap/ext/buses.h>
#else

#include <cstddef>
#include <cstdint>

#if defined(_WIN32)
#define AAP_PUBLIC_API __declspec(dllexport)
#else
#define AAP_PUBLIC_API __attribute__((__visibility__("default")))
#endif

#ifdef __cplusplus
extern "C" {
#endif

enum aap_port_direction {
    AAP_PORT_DIRECTION_INPUT  = 0,
    AAP_PORT_DIRECTION_OUTPUT = 1
};

enum aap_bus_kind {
    AAP_BUS_KIND_AUDIO = 0,
    AAP_BUS_KIND_EVENT = 1
};

typedef struct AAPMidiBufferHeader {
    uint32_t time_options;
    uint32_t length; // Payload size in bytes following this header
} AAPMidiBufferHeader;

typedef struct aap_buffer_t {
    void* impl;
    int32_t (*num_frames)(struct aap_buffer_t* self);
    int32_t (*num_ports)(struct aap_buffer_t* self);
    void* (*get_buffer)(struct aap_buffer_t* self, int32_t index);
    int32_t (*get_buffer_size)(struct aap_buffer_t* self, int32_t index);
    int32_t (*get_bus_count)(struct aap_buffer_t* self, enum aap_bus_kind kind, enum aap_port_direction direction);
    int32_t (*get_audio_channel_count)(struct aap_buffer_t* self, enum aap_port_direction direction, int32_t busIndex);
    float** (*get_audio_channels)(struct aap_buffer_t* self, enum aap_port_direction direction, int32_t busIndex);
    void* (*get_event_buffer)(struct aap_buffer_t* self, enum aap_port_direction direction, int32_t busIndex);
    int32_t (*get_event_buffer_capacity)(struct aap_buffer_t* self, enum aap_port_direction direction, int32_t busIndex);
} aap_buffer_t;

struct AndroidAudioPluginFactory;
struct AndroidAudioPlugin;
struct AndroidAudioPluginHost;

typedef void* (*aap_host_get_extension_func_t)(struct AndroidAudioPluginHost* host, const char* uri);
typedef void (*aap_host_request_process_func_t)(struct AndroidAudioPluginHost* host);

typedef struct AndroidAudioPluginHost {
    void* context;
    aap_host_get_extension_func_t get_extension;
    aap_host_request_process_func_t request_process;
} AndroidAudioPluginHost;

typedef struct AndroidAudioPlugin* (*aap_instantiate_func_t)(
        struct AndroidAudioPluginFactory* pluginFactory,
        const char* pluginUniqueId,
        AndroidAudioPluginHost* host);

typedef void (*aap_release_func_t)(
        struct AndroidAudioPluginFactory* pluginFactory,
        struct AndroidAudioPlugin* instance);

typedef void (*aap_prepare_func_t)(
        struct AndroidAudioPlugin* plugin,
        int sampleRate,
        aap_buffer_t* audioBuffer);

typedef void (*aap_control_func_t)(struct AndroidAudioPlugin* plugin);

typedef void (*aap_process_func_t)(
        struct AndroidAudioPlugin* plugin,
        aap_buffer_t* audioBuffer,
        int32_t frameCount,
        int64_t timeoutInNanoseconds);

typedef void* (*aap_get_extension_func_t)(
        struct AndroidAudioPlugin* plugin,
        const char* uri);

typedef struct AndroidAudioPlugin {
    void* plugin_specific;
    aap_prepare_func_t prepare;
    aap_control_func_t activate;
    aap_process_func_t process;
    aap_control_func_t deactivate;
    aap_get_extension_func_t get_extension;
    void* get_plugin_info; // Optional in standalone test mode
} AndroidAudioPlugin;

typedef struct AndroidAudioPluginFactory {
    aap_instantiate_func_t instantiate;
    aap_release_func_t release;
    void* factory_context;
} AndroidAudioPluginFactory;

#define AAP_PARAMETERS_EXTENSION_URI "urn://androidaudioplugin.org/extensions/parameters/v4"
#define AAP_STATE_EXTENSION_URI      "urn://androidaudioplugin.org/extensions/state/v4"

#define AAP_MAX_PARAMETER_NAME_CHARS 256
#define AAP_MAX_PARAMETER_PATH_CHARS 256
#define AAP_MAX_PARAMETER_ENUM_NAME  256

typedef struct aap_parameter_info_t {
    int16_t stable_id;
    char display_name[AAP_MAX_PARAMETER_NAME_CHARS];
    char path[AAP_MAX_PARAMETER_PATH_CHARS];
    double min_value;
    double max_value;
    double default_value;
    bool per_note_enabled;
} aap_parameter_info_t;

typedef struct aap_parameter_enum_t {
    char name[AAP_MAX_PARAMETER_ENUM_NAME];
    double value;
} aap_parameter_enum_t;

typedef struct aap_parameters_extension_t {
    void* aapxs_context;
    int32_t (*get_parameter_count)(struct aap_parameters_extension_t* ext, AndroidAudioPlugin* plugin);
    aap_parameter_info_t (*get_parameter)(struct aap_parameters_extension_t* ext, AndroidAudioPlugin* plugin, int32_t index);
    double (*get_parameter_property)(struct aap_parameters_extension_t* ext, AndroidAudioPlugin* plugin, int32_t parameterId, int32_t propertyId);
    int32_t (*get_enumeration_count)(struct aap_parameters_extension_t* ext, AndroidAudioPlugin* plugin, int32_t parameterId);
    aap_parameter_enum_t (*get_enumeration)(struct aap_parameters_extension_t* ext, AndroidAudioPlugin* plugin, int32_t parameterId, int32_t enumIndex);
} aap_parameters_extension_t;

typedef struct {
    void* data;
    size_t data_size;
} aap_state_t;

typedef struct aap_state_extension_t {
    void* aapxs_context;
    size_t (*get_state_size)(struct aap_state_extension_t* ext, AndroidAudioPlugin* plugin);
    void (*get_state)(struct aap_state_extension_t* ext, AndroidAudioPlugin* plugin, aap_state_t* destination);
    void (*set_state)(struct aap_state_extension_t* ext, AndroidAudioPlugin* plugin, aap_state_t* source);
} aap_state_extension_t;

AAP_PUBLIC_API AndroidAudioPluginFactory* GetAndroidAudioPluginFactory();

#ifdef __cplusplus
} // extern "C"
#endif

#endif // IRIDES_USE_SYSTEM_AAP_HEADERS
