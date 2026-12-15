#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <errno.h>
#include <libavcodec/avcodec.h>
#include <libavformat/avformat.h>
#include <libavutil/samplefmt.h>
#include <libavutil/error.h>

typedef struct {
    AVFormatContext *fmt;
    AVCodecContext *codec;
    AVPacket *pkt;
    AVFrame *frame;
    int track, rate, ch, draining;
} Decoder;
static Decoder *ptr(jlong p){return (Decoder *)(intptr_t)p;}
static void destroy(Decoder *d){
    if(!d)return;
    av_frame_free(&d->frame);av_packet_free(&d->pkt);
    avcodec_free_context(&d->codec);avformat_close_input(&d->fmt);free(d);
}
JNIEXPORT jlong JNICALL Java_com_sonicworks_studio_NativeFloatDecoder_open
(JNIEnv *env,jclass cls,jstring path,jint rate,jint ch){
    (void)cls;
    if(ch<1||ch>2||rate<8000||rate>192000||!path)return 0;
    const char *name=(*env)->GetStringUTFChars(env,path,0);
    if(!name)return 0;
    Decoder *d=calloc(1,sizeof(*d));if(!d){(*env)->ReleaseStringUTFChars(env,path,name);return 0;}
    int err=avformat_open_input(&d->fmt,name,NULL,NULL);
    (*env)->ReleaseStringUTFChars(env,path,name);
    if(err<0||avformat_find_stream_info(d->fmt,NULL)<0)goto fail;
    d->track=av_find_best_stream(d->fmt,AVMEDIA_TYPE_AUDIO,-1,-1,NULL,0);
    if(d->track<0)goto fail;
    AVCodecParameters *par=d->fmt->streams[d->track]->codecpar;
    const AVCodec *c=par->codec_id==AV_CODEC_ID_AAC?avcodec_find_decoder_by_name("aac"):
        par->codec_id==AV_CODEC_ID_MP3?avcodec_find_decoder_by_name("mp3float"):NULL;
    if(!c)goto fail;
    d->codec=avcodec_alloc_context3(c);
    if(!d->codec||avcodec_parameters_to_context(d->codec,par)<0)goto fail;
    d->codec->request_sample_fmt=AV_SAMPLE_FMT_FLTP;
    d->codec->thread_count=1;
    if(avcodec_open2(d->codec,c,NULL)<0)goto fail;
    d->pkt=av_packet_alloc();d->frame=av_frame_alloc();
    if(!d->pkt||!d->frame)goto fail;
    d->rate=rate;d->ch=ch;
    return (jlong)(intptr_t)d;
fail:
    destroy(d);return 0;
}
JNIEXPORT jint JNICALL Java_com_sonicworks_studio_NativeFloatDecoder_read
(JNIEnv *env,jclass cls,jlong h,jfloatArray out){
    (void)cls;Decoder *d=ptr(h);
    if(!d||!out)return -1;
    for(int tries=0;tries<4096;tries++){
        int r=avcodec_receive_frame(d->codec,d->frame);
        if(r>=0){
            AVFrame *f=d->frame;int n=f->nb_samples,c=f->ch_layout.nb_channels;
            if(f->sample_rate!=d->rate||c!=d->ch||n<=0||n>8192||
               (f->format!=AV_SAMPLE_FMT_FLT&&f->format!=AV_SAMPLE_FMT_FLTP)||
               (*env)->GetArrayLength(env,out)<n*c){av_frame_unref(f);return -2;}
            float buf[16384];
            if(f->format==AV_SAMPLE_FMT_FLTP){
                for(int i=0;i<n;i++)for(int j=0;j<c;j++)buf[i*c+j]=((float *)f->extended_data[j])[i];
            }else{
                const float *src=(const float *)f->extended_data[0];
                for(int i=0;i<n*c;i++)buf[i]=src[i];
            }
            (*env)->SetFloatArrayRegion(env,out,0,n*c,buf);av_frame_unref(f);
            return (*env)->ExceptionCheck(env)?-3:n;
        }
        if(r==AVERROR_EOF)return 0;
        if(r!=AVERROR(EAGAIN)||d->draining)return -4;
        r=av_read_frame(d->fmt,d->pkt);
        if(r==AVERROR_EOF){d->draining=1;if(avcodec_send_packet(d->codec,NULL)<0)return -5;continue;}
        if(r<0)return -6;
        if(d->pkt->stream_index==d->track){r=avcodec_send_packet(d->codec,d->pkt);av_packet_unref(d->pkt);if(r<0)return -7;}
        else av_packet_unref(d->pkt);
    }
    return -8;
}
JNIEXPORT void JNICALL Java_com_sonicworks_studio_NativeFloatDecoder_close
(JNIEnv *env,jclass cls,jlong h){(void)env;(void)cls;destroy(ptr(h));}
