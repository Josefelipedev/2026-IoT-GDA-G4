/**
 * This class is part of the Programming the Internet of Things
 * project, and is available via the MIT License, which can be
 * found in the LICENSE file at the top level of this repository.
 * 
 * You may find it more helpful to your design to adjust the
 * functionality, constants and interfaces (if there are any)
 * provided within in order to meet the needs of your specific
 * Programming the Internet of Things project.
 */

package programmingtheiot.gda.system;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryUsage;
import java.util.logging.Logger;

import programmingtheiot.common.ConfigConst;

/**
 * Shell representation of class for student implementation.
 * 
 */
public class SystemMemUtilTask extends BaseSystemUtilTask
{
	// static
	
	private static final Logger _Logger =
		Logger.getLogger(SystemMemUtilTask.class.getName());
	
	
	// constructors
	
	/**
	 * Default.
	 * 
	 */
	public SystemMemUtilTask()
	{
		super(ConfigConst.MEM_UTIL_NAME, ConfigConst.MEM_UTIL_TYPE);
	}
	
	
	// public methods
	
	@Override
	@SuppressWarnings("deprecation")
	public float getTelemetryValue()
	{
		java.lang.management.OperatingSystemMXBean osBean = ManagementFactory.getOperatingSystemMXBean();
		
		if (osBean instanceof com.sun.management.OperatingSystemMXBean) {
			com.sun.management.OperatingSystemMXBean sunBean = (com.sun.management.OperatingSystemMXBean) osBean;
			double total = (double) sunBean.getTotalPhysicalMemorySize();
			double free  = (double) sunBean.getFreePhysicalMemorySize();
			
			if (total > 0.0d) {
				_Logger.fine("System mem total: " + total + "; free: " + free);
				return (float) ((total - free) / total * 100.0d);
			}
		}
		
		MemoryUsage memUsage = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
		double memUsed = (double) memUsage.getUsed();
		double memMax  = (double) memUsage.getMax();
		
		_Logger.fine("Mem used: " + memUsed + "; Mem Max: " + memMax);
		
		double memUtil = (memUsed / memMax) * 100.0d;
		
		return (float) memUtil;
	}
	
}
