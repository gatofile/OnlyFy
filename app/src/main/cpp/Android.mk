LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := onlyfyaudio
LOCAL_SRC_FILES := audio_sessions.c
LOCAL_CFLAGS := -O2 -Wall -Wextra -Werror -fvisibility=hidden
LOCAL_LDLIBS := -ldl
include $(BUILD_SHARED_LIBRARY)
