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

package programmingtheiot.data;

import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.google.gson.Gson;

public class DataUtil
{
	// static
	
	private static final DataUtil _Instance = new DataUtil();

	/**
	 * Returns the Singleton instance of this class.
	 * 
	 * @return ConfigUtil
	 */
	public static final DataUtil getInstance()
	{
		return _Instance;
	}
	
	
	// private var's
	
	private Gson gson = new Gson();
	
	// constructors
	
	/**
	 * Default (private).
	 * 
	 */
	private DataUtil()
	{
		super();
	}
	
	
	// public methods
	
	public String actuatorDataToJson(ActuatorData actuatorData)
	{
		if (actuatorData == null) {
			return null;
		}
		
		return this.gson.toJson(actuatorData);
	}
	
	public String actuatorDataToTimeAndValueJson(ActuatorData actuatorData)
	{
		return null;
	}
	
	public String sensorDataToJson(SensorData sensorData)
	{
		if (sensorData == null) {
			return null;
		}
		
		return this.gson.toJson(sensorData);
	}
	
	public String sensorDataToTimeAndValueJson(SensorData sensorData)
	{
		return null;
	}
	
	public String systemPerformanceDataToJson(SystemPerformanceData sysPerfData)
	{
		if (sysPerfData == null) {
			return null;
		}
		
		return this.gson.toJson(sysPerfData);
	}
	
	public String systemStateDataToJson(SystemStateData sysStateData)
	{
		return null;
	}
	
	public ActuatorData jsonToActuatorData(String jsonData)
	{
		if (jsonData == null || jsonData.trim().isEmpty()) {
			return null;
		}
		
		return this.gson.fromJson(jsonData, ActuatorData.class);
	}
	
	public SensorData jsonToSensorData(String jsonData)
	{
		if (jsonData == null || jsonData.trim().isEmpty()) {
			return null;
		}
		
		return this.gson.fromJson(jsonData, SensorData.class);
	}
	
	public SystemPerformanceData jsonToSystemPerformanceData(String jsonData)
	{
		if (jsonData == null || jsonData.trim().isEmpty()) {
			return null;
		}
		
		return this.gson.fromJson(jsonData, SystemPerformanceData.class);
	}
	
	public SystemStateData jsonToSystemStateData(String jsonData)
	{
		return null;
	}
	
}
