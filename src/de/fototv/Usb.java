package de.fototv;

import android.content.Context;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Findet eingesteckte USB-Speicher. */
final class Usb {
    static final class Volume {
        final String name;
        final File dir;
        Volume(String name, File dir) {
            this.name = name;
            this.dir = dir;
        }
    }

    static List<Volume> find(Context c) {
        List<Volume> out = new ArrayList<Volume>();
        StorageManager sm = (StorageManager) c.getSystemService(Context.STORAGE_SERVICE);
        for (StorageVolume v : sm.getStorageVolumes()) {
            if (v.isPrimary() || !v.isRemovable()) continue;
            String state = v.getState();
            if (!Environment.MEDIA_MOUNTED.equals(state) && !Environment.MEDIA_MOUNTED_READ_ONLY.equals(state)) continue;
            File dir = path(v);
            if (dir != null) add(out, v.getDescription(c), dir);
        }
        // Manche Fernseher melden den Stick nicht über den StorageManager
        String[] roots = {"/storage", "/mnt/media_rw"};
        for (String root : roots) {
            File[] dirs = new File(root).listFiles();
            if (dirs == null) continue;
            for (File d : dirs) {
                String n = d.getName();
                if (n.equals("self") || n.equals("emulated") || n.startsWith("sdcard")) continue;
                if (d.isDirectory() && d.canRead()) add(out, "USB-Speicher", d);
            }
        }
        return out;
    }

    private static void add(List<Volume> out, String name, File dir) {
        for (Volume v : out) if (v.dir.getName().equals(dir.getName())) return;
        out.add(new Volume(name == null || name.trim().isEmpty() ? "USB-Speicher" : name.trim(), dir));
    }

    private static File path(StorageVolume v) {
        try {
            return new File((String) StorageVolume.class.getMethod("getPath").invoke(v));
        } catch (Exception e) {
            return v.getUuid() == null ? null : new File("/storage", v.getUuid());
        }
    }

    /** Steckt ein Stick, den das System nicht als Speicher bereitstellt? */
    static boolean plugged(Context c) {
        UsbManager um = (UsbManager) c.getSystemService(Context.USB_SERVICE);
        if (um == null) return false;
        for (UsbDevice d : um.getDeviceList().values())
            for (int i = 0; i < d.getInterfaceCount(); i++)
                if (d.getInterface(i).getInterfaceClass() == UsbConstants.USB_CLASS_MASS_STORAGE) return true;
        return false;
    }
}
