package calmaworkBE.service.impl;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

import java.io.ByteArrayOutputStream;
import java.util.Map;

/** Génère une image PNG de QR Code (utilisée dans les e-mails de rappel). */
final class QrCodeImage {

    private QrCodeImage() {
    }

    static byte[] png(String contenu, int taille) throws Exception {
        BitMatrix matrix = new QRCodeWriter().encode(contenu, BarcodeFormat.QR_CODE, taille, taille,
                Map.of(EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M, EncodeHintType.MARGIN, 2));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        MatrixToImageWriter.writeToStream(matrix, "PNG", out);
        return out.toByteArray();
    }
}
