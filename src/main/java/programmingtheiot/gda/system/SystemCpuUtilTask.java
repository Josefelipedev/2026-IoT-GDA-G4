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
import java.lang.management.OperatingSystemMXBean;

import programmingtheiot.common.ConfigConst;


/**
 * Shell representation of class for student implementation.
 * 
 */
public class SystemCpuUtilTask extends BaseSystemUtilTask
{
	// constructors
	
	/**
	 * Default.
	 * 
	 */
	public SystemCpuUtilTask()
	{
		super(ConfigConst.CPU_UTIL_NAME, ConfigConst.CPU_UTIL_TYPE);
	}
	
	
	// public methods
	
	@Override
	@SuppressWarnings("deprecation")
	public float getTelemetryValue()
	{
		OperatingSystemMXBean mxBean = ManagementFactory.getOperatingSystemMXBean();
		
		if (mxBean instanceof com.sun.management.OperatingSystemMXBean) {
			double cpuLoad = ((com.sun.management.OperatingSystemMXBean) mxBean).getSystemCpuLoad();
			
			if (cpuLoad >= 0.0d) {
				return (float) (cpuLoad * 100.0d);
			}
		}
		
		double loadAvg = mxBean.getSystemLoadAverage();
		
		if (loadAvg < 0.0d) {
			return -1.0f;
		}
		
		return (float) Math.min(100.0d, loadAvg / mxBean.getAvailableProcessors() * 100.0d);
	}
	
}
