package app.maoquente.tv;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraMetadata;
import android.hardware.usb.UsbConstants;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Build;
import android.webkit.WebView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Monta o texto da tela "Diagnóstico da câmera": o que a TV, o Android e o WebView enxergam.
 * Só lê informações do aparelho; não abre a câmera nem pede permissão. Cada parte falha sozinha,
 * sem derrubar as outras, porque TVs diferentes recusam consultas diferentes.
 */
final class Diagnostico {
    private static final int MAX_USB = 6;

    private Diagnostico() {
    }

    static String texto(Context c) {
        StringBuilder s = new StringBuilder();
        s.append("App Mão quente ").append(versaoDoApp(c)).append('\n');
        s.append("TV: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append(" (").append(Build.DEVICE)
                .append("), Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        s.append("Sistema: ").append(Build.DISPLAY).append('\n');
        s.append("WebView: ").append(webview(c)).append('\n');
        s.append("Permissão de câmera: ").append(temPermissao(c) ? "concedida" : "ainda não concedida").append('\n');
        s.append(camera2(c));
        s.append(cameraAntiga());
        s.append(recursos(c));
        s.append(usb(c));
        s.append("Câmera lida pelo app: ").append(CameraNativa.estado).append('\n');
        return s.toString();
    }

    private static String versaoDoApp(Context c) {
        try {
            return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Throwable e) {
            return "?";
        }
    }

    private static String webview(Context c) {
        try {
            PackageInfo p = null;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) p = WebView.getCurrentWebViewPackage();
            if (p == null) p = c.getPackageManager().getPackageInfo("com.google.android.webview", 0);
            return p.packageName + " " + p.versionName;
        } catch (Throwable e) {
            return "não identificado";
        }
    }

    private static boolean temPermissao(Context c) {
        try {
            return c.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable e) {
            return false;
        }
    }

    private static String plural(int n) {
        return n + (n == 1 ? " câmera" : " câmeras");
    }

    /** Quantas câmeras o Android lista agora, para o jogo saber se vale ler a câmera pelo app. */
    static int camerasDoAndroid(Context c) {
        try {
            CameraManager m = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
            return m == null ? 0 : m.getCameraIdList().length;
        } catch (Throwable e) {
            return 0;
        }
    }

    /** A lista que os apps de hoje usam, e a mesma que o WebView consulta. */
    private static String camera2(Context c) {
        try {
            CameraManager m = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
            if (m == null) return "Android (Camera2): serviço de câmera ausente\n";
            String[] ids = m.getCameraIdList();
            StringBuilder s = new StringBuilder("Android (Camera2): ").append(plural(ids.length)).append('\n');
            for (String id : ids) {
                s.append(" · ").append(id).append(": ");
                try {
                    CameraCharacteristics k = m.getCameraCharacteristics(id);
                    Integer lado = k.get(CameraCharacteristics.LENS_FACING);
                    Integer nivel = k.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL);
                    s.append(lado == null ? "lado desconhecido"
                            : lado == CameraMetadata.LENS_FACING_FRONT ? "frontal"
                            : lado == CameraMetadata.LENS_FACING_BACK ? "traseira" : "externa (USB)");
                    s.append(", nível ").append(nivel == null ? "?"
                            : nivel == CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY ? "antigo"
                            : nivel == CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL ? "externo"
                            : nivel == CameraMetadata.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED ? "limitado" : "completo");
                } catch (Throwable e) {
                    s.append("sem detalhes (").append(e.getClass().getSimpleName()).append(')');
                }
                s.append('\n');
            }
            return s.toString();
        } catch (Throwable e) {
            return "Android (Camera2): erro " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ", " + e.getMessage()) + "\n";
        }
    }

    /** A API de câmera anterior: algumas TVs só respondem por ela. */
    @SuppressWarnings("deprecation")
    private static String cameraAntiga() {
        try {
            return "Android (API antiga): " + plural(android.hardware.Camera.getNumberOfCameras()) + "\n";
        } catch (Throwable e) {
            return "Android (API antiga): erro " + e.getClass().getSimpleName() + "\n";
        }
    }

    private static String recursos(Context c) {
        try {
            PackageManager p = c.getPackageManager();
            return "Recursos da TV: câmera " + simNao(p.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY))
                    + ", câmera externa " + simNao(p.hasSystemFeature(PackageManager.FEATURE_CAMERA_EXTERNAL))
                    + ", porta USB para aparelhos " + simNao(p.hasSystemFeature(PackageManager.FEATURE_USB_HOST)) + "\n";
        } catch (Throwable e) {
            return "Recursos da TV: erro " + e.getClass().getSimpleName() + "\n";
        }
    }

    private static String simNao(boolean b) {
        return b ? "sim" : "não";
    }

    /** O que está ligado nas portas USB. Uma câmera aparece aqui como aparelho de VÍDEO mesmo que o Android não a ofereça aos apps. */
    private static String usb(Context c) {
        try {
            UsbManager m = (UsbManager) c.getSystemService(Context.USB_SERVICE);
            if (m == null) return "USB: serviço ausente\n";
            List<String> video = new ArrayList<>();
            List<String> outros = new ArrayList<>();
            int hubs = 0;
            for (UsbDevice d : m.getDeviceList().values()) {
                boolean eVideo = d.getDeviceClass() == UsbConstants.USB_CLASS_VIDEO;
                boolean eAudio = d.getDeviceClass() == UsbConstants.USB_CLASS_AUDIO;
                boolean eHub = d.getDeviceClass() == UsbConstants.USB_CLASS_HUB;
                boolean eDisco = false;
                boolean eTeclado = false;
                boolean eSemFio = d.getDeviceClass() == UsbConstants.USB_CLASS_WIRELESS_CONTROLLER;
                for (int i = 0; i < d.getInterfaceCount(); i++) {
                    int classe = d.getInterface(i).getInterfaceClass();
                    if (classe == UsbConstants.USB_CLASS_VIDEO) eVideo = true;
                    else if (classe == UsbConstants.USB_CLASS_AUDIO) eAudio = true;
                    else if (classe == UsbConstants.USB_CLASS_MASS_STORAGE) eDisco = true;
                    else if (classe == UsbConstants.USB_CLASS_HID) eTeclado = true;
                    else if (classe == UsbConstants.USB_CLASS_WIRELESS_CONTROLLER) eSemFio = true;
                    else if (classe == UsbConstants.USB_CLASS_HUB) eHub = true;
                }
                String nome = null;
                try {
                    nome = d.getProductName();
                } catch (Throwable e) {
                    // algumas TVs escondem o nome
                }
                String linha = String.format(Locale.ROOT, " · %04x:%04x", d.getVendorId(), d.getProductId())
                        + (nome == null || nome.trim().isEmpty() ? "" : " " + nome.trim())
                        + (eVideo ? " [VÍDEO]" : eAudio ? " [áudio]" : eHub ? " [hub]" : eDisco ? " [armazenamento]"
                        : eTeclado ? " [controle ou teclado]" : eSemFio ? " [sem fio]" : "");
                if (eVideo) video.add(linha);
                else if (eHub) hubs++;          // os hubs só entram na conta: não ajudam a achar a câmera
                else outros.add(linha);
            }
            int total = video.size() + outros.size() + hubs;
            StringBuilder s = new StringBuilder("USB: ").append(total).append(total == 1 ? " aparelho" : " aparelhos")
                    .append(", ").append(video.size()).append(" de vídeo, ").append(hubs).append(hubs == 1 ? " hub\n" : " hubs\n");
            video.addAll(outros);
            for (int i = 0; i < video.size() && i < MAX_USB; i++) s.append(video.get(i)).append('\n');
            if (video.size() > MAX_USB) s.append(" · e mais ").append(video.size() - MAX_USB).append('\n');
            return s.toString();
        } catch (Throwable e) {
            return "USB: erro " + e.getClass().getSimpleName() + "\n";
        }
    }
}
