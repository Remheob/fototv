#pragma once
#include <stdio.h>
enum { ANDROID_LOG_DEBUG=3, ANDROID_LOG_INFO, ANDROID_LOG_WARN, ANDROID_LOG_ERROR };
#define __android_log_print(p,t,...) (fprintf(stderr,"[%d %s] ",p,t), fprintf(stderr,__VA_ARGS__), fputc('\n',stderr))
