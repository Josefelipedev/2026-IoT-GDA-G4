package programmingtheiot.gda.system;

import java.io.File;
import java.util.logging.Logger;

import programmingtheiot.common.ConfigConst;

public class SystemDiskUtilTask extends BaseSystemUtilTask
{
	private static final Logger _Logger =
		Logger.getLogger(SystemDiskUtilTask.class.getName());
	
	public SystemDiskUtilTask()
	{
		super(ConfigConst.DISK_UTIL_NAME, ConfigConst.DISK_UTIL_TYPE);
	}
	
	@Override
	public float getTelemetryValue()
	{
		double total  = 0.0d;
		double usable = 0.0d;
		
		for (File root : File.listRoots()) {
			total  += root.getTotalSpace();
			usable += root.getUsableSpace();
		}
		
		if (total <= 0.0d) {
			return 0.0f;
		}
		
		_Logger.fine("Disk total: " + total + "; usable: " + usable);
		
		return (float) ((total - usable) / total * 100.0d);
	}
}
