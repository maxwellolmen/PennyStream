package com.maxwellolmen.pennystream;

import javax.sound.sampled.*;
import java.io.*;
import java.net.*;

public class PennyStream {
    public static void main(String[] args) throws LineUnavailableException, IOException, InterruptedException {
        int sampleRate = 44100;
        int channels = 2;
        int bits = 16;
        int udpPort = 5005;

        AudioFormat format = new AudioFormat(44100.0f, 16, 2, true, false);
        Mixer.Info[] infos = AudioSystem.getMixerInfo();

        Mixer mixer = null;
        DataLine.Info lineInfo = null;
        for (Mixer.Info info : infos) {
            if (info.getName().equals("External Microphone")) {
                mixer = AudioSystem.getMixer(info);
                lineInfo = new DataLine.Info(TargetDataLine.class, format);
            }
        }

        if (mixer == null) {
            return;
        }

        final TargetDataLine line = (TargetDataLine) mixer.getLine(lineInfo);
        line.open(format);
        line.start();

        ProcessBuilder pb = new ProcessBuilder(
                "ffmpeg",
                "-f", "s16le",              // PCM 16-bit little-endian
                "-ar", String.valueOf(sampleRate),
                "-ac", String.valueOf(channels),
                "-i", "pipe:0",             // input from stdin
                "-f", "mp3",                // output format mp3
                "-b:a", "128k",             // bitrate
                "pipe:1"                   // output to stdout
        );
        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        Process ffmpeg = pb.start();

        OutputStream ffmpegIn = ffmpeg.getOutputStream();
        InputStream ffmpegOut = ffmpeg.getInputStream();

        Thread micThread = new Thread(() -> {
            byte[] buffer = new byte[4096];
            try {
                while (!Thread.currentThread().isInterrupted()) {
                    int bytesRead = line.read(buffer, 0, buffer.length);
                    if (bytesRead > 0) {
                        ffmpegIn.write(buffer, 0, bytesRead);
                        ffmpegIn.flush();
                    }
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        });
        micThread.start();

        // UDP setup
        DatagramSocket socket = new DatagramSocket();
        socket.setBroadcast(true);
        InetAddress broadcastAddr = InetAddress.getByName("255.255.255.255");

        byte[] mp3Buffer = new byte[1024];
        int readBytes;

        System.out.println("Streaming MP3 over UDP on port " + udpPort);

        // Read encoded MP3 bytes from FFmpeg and broadcast over UDP
        while ((readBytes = ffmpegOut.read(mp3Buffer)) != -1) {
            DatagramPacket packet = new DatagramPacket(mp3Buffer, readBytes, broadcastAddr, udpPort);
            socket.send(packet);
        }

        // Cleanup
        micThread.interrupt();
        line.close();
        ffmpegIn.close();
        ffmpegOut.close();
        socket.close();
        ffmpeg.waitFor();
    }
}