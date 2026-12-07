package android.os;

/** Stub: see sysstubs/build.gradle.kts. */
public abstract class UpdateEngineCallback {
    public abstract void onStatusUpdate(int status, float percent);
    public abstract void onPayloadApplicationComplete(int errorCode);
}
