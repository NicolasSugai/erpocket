package br.erpocket.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Provedor mínimo para compartilhar o arquivo de backup (WhatsApp, Drive,
 * e-mail…) sem dependência externa. Serve apenas arquivos da pasta
 * cache/backups (backup e recibo de cobrança em PDF), somente leitura, com permissão temporária por intent.
 */
public class BackupProvider extends ContentProvider {

    public static final String AUTORIDADE = "br.erpocket.app.fileprovider";

    public static Uri uriPara(File arquivo) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTORIDADE)
                .appendPath(arquivo.getName())
                .build();
    }

    private File arquivoDaUri(Uri uri) throws FileNotFoundException {
        String nome = uri.getLastPathSegment();
        if (nome == null || nome.contains("/") || nome.contains(".."))
            throw new FileNotFoundException("arquivo inválido");
        File f = new File(new File(getContext().getCacheDir(), "backups"), nome);
        if (!f.exists()) throw new FileNotFoundException("arquivo não encontrado");
        return f;
    }

    @Override public boolean onCreate() { return true; }

    @Override public ParcelFileDescriptor openFile(Uri uri, String mode)
            throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("somente leitura");
        return ParcelFileDescriptor.open(arquivoDaUri(uri),
                ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override public String getType(Uri uri) {
        String nome = uri.getLastPathSegment();
        if (nome != null && nome.toLowerCase().endsWith(".pdf"))
            return "application/pdf";
        if (nome != null && nome.toLowerCase().endsWith(".apk"))
            return "application/vnd.android.package-archive";
        return "application/json";
    }

    @Override public Cursor query(Uri uri, String[] proj, String sel,
                                  String[] args, String ordem) {
        MatrixCursor c = new MatrixCursor(
                new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        try {
            File f = arquivoDaUri(uri);
            c.addRow(new Object[]{f.getName(), f.length()});
        } catch (Exception ignored) { }
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
}
