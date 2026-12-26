package de.eldin.skytrack.hit;

import java.awt.FileDialog;
import java.awt.Frame;
import java.io.File;
import java.nio.charset.StandardCharsets;

/** Small program of its own: asks for a .wav file and prints its path. */
public final class WavPicker {
    public static void main(String[] args) {
        FileDialog dialog = new FileDialog((Frame) null, "SkyTrack: choose a .wav sound", FileDialog.LOAD);
        dialog.setFile("*.wav");
        dialog.setAlwaysOnTop(true);
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            System.out.writeBytes(new File(dialog.getDirectory(), dialog.getFile()).getAbsolutePath().getBytes(StandardCharsets.UTF_8));
            System.out.flush();
        }
        System.exit(0);
    }
}
