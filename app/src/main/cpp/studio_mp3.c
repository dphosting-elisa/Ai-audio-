#include <jni.h>
#include <stdint.h>
#include <lame.h>
static lame_t handle(jlong p){return (lame_t)(intptr_t)p;}
JNIEXPORT jlong JNICALL Java_com_sonicworks_studio_NativeMp3_open
(JNIEnv *env,jclass cls,jint rate,jint ch,jint bitrate){
    (void)env;(void)cls;
    if((ch!=1&&ch!=2)||(rate!=32000&&rate!=44100&&rate!=48000)||(bitrate!=128000&&bitrate!=320000))return 0;
    lame_t g=lame_init();if(!g)return 0;
    if(lame_set_in_samplerate(g,rate)<0||lame_set_out_samplerate(g,rate)<0||
       lame_set_num_channels(g,ch)<0||lame_set_brate(g,bitrate/1000)<0||
       lame_set_VBR(g,vbr_off)<0||lame_set_mode(g,ch==1?MONO:JOINT_STEREO)<0||
       lame_set_quality(g,2)<0||lame_set_bWriteVbrTag(g,0)<0||lame_init_params(g)<0){
        lame_close(g);return 0;
    }
    return (jlong)(intptr_t)g;
}
JNIEXPORT jint JNICALL Java_com_sonicworks_studio_NativeMp3_encode
(JNIEnv *env,jclass cls,jlong p,jfloatArray pcm,jint frames,jint ch,jbyteArray bytes){
    (void)cls;
    if(!p||frames<1||frames>4096||(ch!=1&&ch!=2)||
       (*env)->GetArrayLength(env,pcm)<frames*ch||(*env)->GetArrayLength(env,bytes)<16384)return -99;
    float input[8192];unsigned char output[16384];
    (*env)->GetFloatArrayRegion(env,pcm,0,frames*ch,input);
    if((*env)->ExceptionCheck(env))return -99;
    int n=ch==2?lame_encode_buffer_interleaved_ieee_float(handle(p),input,frames,output,sizeof(output)):
        lame_encode_buffer_ieee_float(handle(p),input,input,frames,output,sizeof(output));
    if(n>0&&n<=(int)sizeof(output))(*env)->SetByteArrayRegion(env,bytes,0,n,(jbyte*)output);
    return n;
}
JNIEXPORT jint JNICALL Java_com_sonicworks_studio_NativeMp3_flush
(JNIEnv *env,jclass cls,jlong p,jbyteArray bytes){
    (void)cls;if(!p||(*env)->GetArrayLength(env,bytes)<16384)return -99;
    unsigned char output[16384];int n=lame_encode_flush(handle(p),output,sizeof(output));
    if(n>0&&n<=(int)sizeof(output))(*env)->SetByteArrayRegion(env,bytes,0,n,(jbyte*)output);
    return n;
}
JNIEXPORT void JNICALL Java_com_sonicworks_studio_NativeMp3_close
(JNIEnv *env,jclass cls,jlong p){(void)env;(void)cls;if(p)lame_close(handle(p));}
