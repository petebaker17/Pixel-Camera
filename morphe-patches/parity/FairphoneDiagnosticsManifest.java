import com.reandroid.arsc.chunk.xml.AndroidManifestBlock;
import com.reandroid.arsc.chunk.xml.ResXmlElement;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Adds the diagnostics launcher to the compiled manifest used by the Fairphone bundle. */
class FairphoneDiagnosticsManifest {
    private static final int ANDROID_LABEL = 0x01010001;
    private static final int ANDROID_NAME = 0x01010003;
    private static final int ANDROID_EXPORTED = 0x01010010;
    private static final int ANDROID_PROCESS = 0x01010011;
    private static final int ANDROID_TASK_AFFINITY = 0x01010012;

    public static void main(String[] args) throws IOException {
        Path path = Path.of(args[0]);
        AndroidManifestBlock manifest;
        try (var input = Files.newInputStream(path)) {
            manifest = AndroidManifestBlock.load(input);
        }
        ResXmlElement activity = manifest.getApplicationElement().newElement("activity");
        string(activity, "name", ANDROID_NAME, "com.google.android.patch.cameralooks.FairphoneDiagnosticsActivity");
        string(activity, "label", ANDROID_LABEL, "Camera diagnostics");
        string(activity, "process", ANDROID_PROCESS, ":camera_diagnostics");
        string(activity, "taskAffinity", ANDROID_TASK_AFFINITY, manifest.getPackageName() + ".diagnostics");
        activity.getOrCreateAndroidAttribute("exported", ANDROID_EXPORTED).setValueAsBoolean(true);
        ResXmlElement filter = activity.newElement("intent-filter");
        string(filter.newElement("action"), "name", ANDROID_NAME, "android.intent.action.MAIN");
        string(filter.newElement("category"), "name", ANDROID_NAME, "android.intent.category.LAUNCHER");
        manifest.refreshFull();
        Files.write(path, manifest.getBytes());
    }

    private static void string(ResXmlElement element, String name, int id, String value) {
        element.getOrCreateAndroidAttribute(name, id).setValueAsString(value);
    }
}
