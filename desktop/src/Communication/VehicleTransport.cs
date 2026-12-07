using System;
using System.Globalization;
using System.Text.RegularExpressions;
using Microsoft.Win32;

namespace RmControl
{
    public static class VehicleTransport
    {
        internal static ulong? AddressForPort(string instance, string registeredPort, string selectedPort)
        {
            if (!String.Equals(registeredPort, selectedPort, StringComparison.OrdinalIgnoreCase)) return null;
            var match = Regex.Match(instance ?? "", @"&([0-9A-F]{12})_C[0-9A-F]{8}$", RegexOptions.IgnoreCase);
            if (!match.Success) return null;
            ulong address = UInt64.Parse(match.Groups[1].Value, NumberStyles.HexNumber, CultureInfo.InvariantCulture);
            return address == 0 ? (ulong?)null : address;
        }

        public static bool TryGetBluetoothAddress(string selectedPort, out ulong address)
        {
            if (!Regex.IsMatch(selectedPort ?? "", "^COM[0-9]+$", RegexOptions.IgnoreCase))
                throw new ArgumentException("请选择有效串口");
            address = 0;
            using (var devices = Registry.LocalMachine.OpenSubKey(@"SYSTEM\CurrentControlSet\Enum\BTHENUM"))
            {
                if (devices == null) return false;
                foreach (string serviceName in devices.GetSubKeyNames())
                {
                    if (!serviceName.StartsWith("{00001101-0000-1000-8000-00805F9B34FB}_", StringComparison.OrdinalIgnoreCase)) continue;
                    using (var service = devices.OpenSubKey(serviceName))
                    {
                        if (service == null) continue;
                        foreach (string instance in service.GetSubKeyNames())
                        using (var parameters = service.OpenSubKey(instance + @"\Device Parameters"))
                        {
                            if (parameters == null) continue;
                            var found = AddressForPort(instance, parameters.GetValue("PortName") as string, selectedPort);
                            if (!found.HasValue) continue;
                            address = found.Value;
                            return true;
                        }
                    }
                }
            }
            return false;
        }
    }
}
