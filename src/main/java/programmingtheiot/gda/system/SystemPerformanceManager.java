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

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import programmingtheiot.common.ConfigConst;
import programmingtheiot.common.ConfigUtil;
import programmingtheiot.common.IDataMessageListener;
import programmingtheiot.common.ResourceNameEnum;
import programmingtheiot.data.SystemPerformanceData;

public class SystemPerformanceManager
{
	// static
	
	private static final Logger _Logger =
		Logger.getLogger(SystemPerformanceManager.class.getName());
	
	
	// private var's
	
	private int pollRate = ConfigConst.DEFAULT_POLL_CYCLES;
	
	private ScheduledExecutorService schedExecSvc = null;
	private SystemCpuUtilTask sysCpuUtilTask = null;
	private SystemMemUtilTask sysMemUtilTask = null;
	private SystemDiskUtilTask sysDiskUtilTask = null;
	
	private String locationID = ConfigConst.NOT_SET;
	private IDataMessageListener dataMsgListener = null;
	
	private Runnable taskRunner = null;
	private boolean  isStarted  = false;
	
	
	// constructors
	
	/**
	 * Default.
	 * 
	 */
	public SystemPerformanceManager()
	{
		this.pollRate =
			ConfigUtil.getInstance().getInteger(
				ConfigConst.GATEWAY_DEVICE, ConfigConst.POLL_CYCLES_KEY, ConfigConst.DEFAULT_POLL_CYCLES);
		
		if (this.pollRate <= 0) {
			this.pollRate = ConfigConst.DEFAULT_POLL_CYCLES;
		}
		
		this.locationID =
			ConfigUtil.getInstance().getProperty(
				ConfigConst.GATEWAY_DEVICE, ConfigConst.DEVICE_LOCATION_ID_KEY, ConfigConst.NOT_SET);
		
		this.schedExecSvc    = Executors.newScheduledThreadPool(1);
		this.sysCpuUtilTask  = new SystemCpuUtilTask();
		this.sysMemUtilTask  = new SystemMemUtilTask();
		this.sysDiskUtilTask = new SystemDiskUtilTask();
		
		this.taskRunner = () -> {
			this.handleTelemetry();
		};
	}
	
	
	// public methods
	
	public void handleTelemetry()
	{
		float cpuUtil  = this.sysCpuUtilTask.getTelemetryValue();
		float memUtil  = this.sysMemUtilTask.getTelemetryValue();
		float diskUtil = this.sysDiskUtilTask.getTelemetryValue();
		
		_Logger.info(
			"CPU utilization: " + cpuUtil + ", Mem utilization: " + memUtil + ", Disk utilization: " + diskUtil);
		
		SystemPerformanceData sysPerfData = new SystemPerformanceData();
		sysPerfData.setLocationID(this.locationID);
		sysPerfData.setCpuUtilization(cpuUtil);
		sysPerfData.setMemoryUtilization(memUtil);
		sysPerfData.setDiskUtilization(diskUtil);
		
		if (this.dataMsgListener != null) {
			this.dataMsgListener.handleSystemPerformanceMessage(
				ResourceNameEnum.GDA_SYSTEM_PERF_MSG_RESOURCE, sysPerfData);
		}
	}
	
	public void setDataMessageListener(IDataMessageListener listener)
	{
		if (listener != null) {
			this.dataMsgListener = listener;
		}
	}
	
	public boolean startManager()
	{
		if (! this.isStarted) {
			_Logger.info("SystemPerformanceManager is starting...");
			
			if (this.schedExecSvc == null || this.schedExecSvc.isShutdown()) {
				this.schedExecSvc = Executors.newScheduledThreadPool(1);
			}
			
			ScheduledFuture<?> futureTask =
				this.schedExecSvc.scheduleAtFixedRate(this.taskRunner, 1L, this.pollRate, TimeUnit.SECONDS);
			
			this.isStarted = true;
		} else {
			_Logger.info("SystemPerformanceManager is already started.");
		}
		
		return this.isStarted;
	}
	
	public boolean stopManager()
	{
		if (! this.isStarted) {
			_Logger.info("SystemPerformanceManager is already stopped.");
			return false;
		}
		
		this.schedExecSvc.shutdown();
		
		try {
			if (! this.schedExecSvc.awaitTermination(5L, TimeUnit.SECONDS)) {
				this.schedExecSvc.shutdownNow();
			}
		} catch (InterruptedException e) {
			this.schedExecSvc.shutdownNow();
			Thread.currentThread().interrupt();
		}
		
		this.isStarted = false;
		
		_Logger.info("SystemPerformanceManager is stopped.");
		
		return true;
	}
	
}
