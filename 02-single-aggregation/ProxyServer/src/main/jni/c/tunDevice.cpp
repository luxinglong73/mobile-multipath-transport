#include "stdio.h"
#include "stdlib.h"
#include "string.h"
#include "unistd.h"
#include "arpa/inet.h"
#include "netinet/in.h"
#include "sys/ioctl.h"
#include "sys/socket.h"
#include "sys/stat.h"
#include "sys/types.h"
#include "errno.h"
#include "fcntl.h"
#include "net/if.h"
#include "linux/if_tun.h"

#include "com_neu_tun_TunDevice.h"

void throwException(JNIEnv *env, const char *exceptionClassName, int error) {
    jclass exceptionClass;
    exceptionClass = env->FindClass(exceptionClassName);
    env->ThrowNew(exceptionClass, strerror(error));
}

JNIEXPORT jint JNICALL Java_com_neu_tun_TunDevice_open(JNIEnv * env, jclass obj, jstring deviceName) {
    const char * name = env->GetStringUTFChars(deviceName, NULL);
    int fd;
    if ((fd = open("/dev/net/tun", O_RDWR|O_NONBLOCK)) == -1) {
//    if ((fd = open("/dev/net/tun", O_RDWR)) == -1) {
        throwException(env, "java/io/IOException", errno);
    } else {
        ifreq ifr;
        memset(&ifr, 0, sizeof(ifr));
        ifr.ifr_flags = IFF_TUN | IFF_NO_PI;
        strncpy(ifr.ifr_name, name, sizeof(ifr.ifr_name));
        if (ioctl(fd, TUNSETIFF, &ifr) == -1) {
            printf("close fd\n");
            close(fd);
            throwException(env, "java/io/IOException", errno);
        }
    }
    env->ReleaseStringUTFChars(deviceName, name);
    return (jint)fd;
}

JNIEXPORT jint JNICALL Java_com_neu_tun_TunDevice_read(JNIEnv * env, jclass obj, jstring deviceName, jint fd, jobject packet) {
//    printf("read 1\n");
    jclass class1 = env->GetObjectClass(packet);
    jmethodID methodIsDirect = env->GetMethodID(class1, "isDirect", "()Z");
    jboolean isDirect = env->CallBooleanMethod(packet, methodIsDirect);
    jmethodID methodIdGetPosition = env->GetMethodID(class1, "position", "()I");
    jint position = env->CallIntMethod(packet, methodIdGetPosition);
    jmethodID methodIdRemaining = env->GetMethodID(class1, "remaining", "()I");
    jint remaining = env->CallIntMethod(packet, methodIdRemaining);
    jint bytesRead = 0;
//    printf("read 2\n");
    if (isDirect == JNI_TRUE) {
//        printf("read 3\n");
        jbyte * _packet = (jbyte *)env->GetDirectBufferAddress(packet);
        if ((bytesRead = read(fd, _packet, remaining)) == -1) {
            throwException(env, "java/io/IOException", errno);
        } else {
            jmethodID methodIdSetPosition = env->GetMethodID(class1, "position", "(I)Ljava/nio/Buffer;");
            env->CallObjectMethod(packet, methodIdSetPosition, position + bytesRead);
        }
    } else {
//        printf("read 4\n");
        jmethodID methodArray = env->GetMethodID(class1, "array", "()[B");
        jmethodID methodArrayOffset = env->GetMethodID(class1, "arrayOffset", "()I");
        jbyteArray array = (jbyteArray)env->CallObjectMethod(packet, methodArray);
        jint arrayOffset = env->CallIntMethod(packet, methodArrayOffset);
        jboolean isCopy;
        jbyte *byteArray = env->GetByteArrayElements(array, &isCopy);
        if ((bytesRead = read(fd, byteArray + arrayOffset + position, remaining)) == -1) {
//            printf("read 5\n");
//            throwException(env, "java/io/IOException", errno);
        } else {
//            printf("read 6\n");
            jmethodID methodIdSetPosition = env->GetMethodID(class1, "position", "(I)Ljava/nio/Buffer;");
            env->CallObjectMethod(packet, methodIdSetPosition, position + bytesRead);
        }
//        printf("read 7\n");
        env->ReleaseByteArrayElements(array, byteArray, 0);
//        printf("read 8\n");
    }
//    printf("read 9\n");
    return bytesRead;
}

JNIEXPORT jint JNICALL Java_com_neu_tun_TunDevice_write(JNIEnv * env, jclass obj, jstring deviceName, jint fd, jobject packet) {

    jclass class1 = env->GetObjectClass(packet);
    jmethodID methodIsDirect = env->GetMethodID(class1, "isDirect", "()Z");
    jboolean isDirect = env->CallBooleanMethod(packet, methodIsDirect);
    jmethodID methodIdGetPosition = env->GetMethodID(class1, "position", "()I");
    jint position = env->CallIntMethod( packet, methodIdGetPosition);
    jmethodID methodIdRemaining = env->GetMethodID(class1, "remaining", "()I");
    jint remaining = env->CallIntMethod(packet, methodIdRemaining);
    jint bytesWritten = 0;
    if (isDirect == JNI_TRUE) {
        const jbyte *_packet = (jbyte *)env->GetDirectBufferAddress(packet);
        if ((bytesWritten = write(fd, _packet, remaining)) == -1) {
            throwException(env, "java/io/IOException", errno);
        } else {
            jmethodID methodIdSetPosition = env->GetMethodID(class1, "position", "(I)Ljava/nio/Buffer;");
            env->CallObjectMethod(packet, methodIdSetPosition, position + bytesWritten);
        }
    } else {
        jmethodID methodArray = env->GetMethodID(class1, "array", "()[B");
        jmethodID methodArrayOffset = env->GetMethodID(class1, "arrayOffset", "()I");
        jbyteArray array = (jbyteArray)env->CallObjectMethod(packet, methodArray);
        jint arrayOffset = env->CallIntMethod(packet, methodArrayOffset);
        jboolean isCopy;
        jbyte *byteArray = env->GetByteArrayElements(array, &isCopy);
        if ((bytesWritten = write(fd, byteArray + arrayOffset + position, remaining)) == -1) {
            throwException(env, "java/io/IOException", errno);
        } else {
            jmethodID methodIdSetPosition = env->GetMethodID(class1, "position", "(I)Ljava/nio/Buffer;");
            env->CallObjectMethod(packet, methodIdSetPosition, position + bytesWritten);
        }
        env->ReleaseByteArrayElements(array, byteArray, 0);
    }
    return bytesWritten;
}

JNIEXPORT void JNICALL Java_com_neu_tun_TunDevice_close(JNIEnv * env, jclass obj, jstring deviceName, jint fd) {
    if (close(fd) == -1) {
        throwException(env, "java/io/IOException", errno);
    }
}


JNIEXPORT jbyteArray JNICALL Java_com_neu_tun_TunDevice_readTest(JNIEnv * env, jclass obj, jint fd) {
    char packet[32767];
    jbyte buffer[32767];
    int length = read(fd, packet, sizeof(packet));

    if(length<0) length=0;
    for(int i=0; i<length; i++) {
        buffer[i] = packet[i];
    }
//    printf("length: %d",length);

    jbyteArray packetArray = env->NewByteArray(length);
    env->SetByteArrayRegion(packetArray, 0, length, (jbyte *)buffer);

//    close(interface);

    return packetArray;
}
