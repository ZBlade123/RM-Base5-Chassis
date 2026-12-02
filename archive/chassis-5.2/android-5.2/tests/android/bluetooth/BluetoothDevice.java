package android.bluetooth;
import java.io.IOException;
import java.util.UUID;
public abstract class BluetoothDevice {
    public abstract BluetoothSocket createRfcommSocketToServiceRecord(UUID service) throws IOException;
}
