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

package programmingtheiot.gda.app;

import java.util.logging.Level;
import java.util.logging.Logger;

import programmingtheiot.common.ConfigConst;
import programmingtheiot.common.ConfigUtil;
import programmingtheiot.common.IActuatorDataListener;
import programmingtheiot.common.IDataMessageListener;
import programmingtheiot.common.ResourceNameEnum;

import programmingtheiot.data.ActuatorData;
import programmingtheiot.data.DataUtil;
import programmingtheiot.data.SensorData;
import programmingtheiot.data.SystemPerformanceData;

import programmingtheiot.gda.connection.CloudClientConnector;
import programmingtheiot.gda.connection.CoapServerGateway;
import programmingtheiot.gda.connection.IPersistenceClient;
import programmingtheiot.gda.connection.IPubSubClient;
import programmingtheiot.gda.connection.IRequestResponseClient;
import programmingtheiot.gda.connection.MqttClientConnector;
import programmingtheiot.gda.connection.RedisPersistenceAdapter;
import programmingtheiot.gda.connection.SmtpClientConnector;

import programmingtheiot.gda.system.SystemPerformanceManager;

public class DeviceDataManager implements IDataMessageListener
{
	// static
	
	private static final Logger _Logger =
		Logger.getLogger(DeviceDataManager.class.getName());

	// the GDA listens to everything the CDA sends upstream
	private static final ResourceNameEnum[] CDA_UPSTREAM_TOPICS = {
		ResourceNameEnum.CDA_ACTUATOR_RESPONSE_RESOURCE,
		ResourceNameEnum.CDA_SENSOR_MSG_RESOURCE,
		ResourceNameEnum.CDA_SYSTEM_PERF_MSG_RESOURCE
	};

	// private var's
	
	private boolean enableMqttClient = true;
	private boolean enableCoapServer = false;
	private boolean enableCloudClient = false;
	private boolean enableSmtpClient = false;
	private boolean enablePersistenceClient = false;
	private boolean enableSystemPerf = false;
	
	private IActuatorDataListener actuatorDataListener = null;
	private IPubSubClient mqttClient = null;
	private IPubSubClient cloudClient = null;
	private IPersistenceClient persistenceClient = null;
	private IRequestResponseClient smtpClient = null;
	private CoapServerGateway coapServer = null;
	private SystemPerformanceManager sysPerfMgr = null;
	
	// constructors
	
	public DeviceDataManager()
	{
		super();
		
		ConfigUtil configUtil = ConfigUtil.getInstance();
		
		this.enableMqttClient =
			configUtil.getBoolean(ConfigConst.GATEWAY_DEVICE, ConfigConst.ENABLE_MQTT_CLIENT_KEY);
		
		this.enableCoapServer =
			configUtil.getBoolean(ConfigConst.GATEWAY_DEVICE, ConfigConst.ENABLE_COAP_SERVER_KEY);
		
		this.enableCloudClient =
			configUtil.getBoolean(ConfigConst.GATEWAY_DEVICE, ConfigConst.ENABLE_CLOUD_CLIENT_KEY);
		
		this.enableSmtpClient =
			configUtil.getBoolean(ConfigConst.GATEWAY_DEVICE, ConfigConst.ENABLE_SMTP_CLIENT_KEY);
		
		this.enablePersistenceClient =
			configUtil.getBoolean(ConfigConst.GATEWAY_DEVICE, ConfigConst.ENABLE_PERSISTENCE_CLIENT_KEY);
		
		initManager();
	}
	
	public DeviceDataManager(
		boolean enableMqttClient,
		boolean enableCoapClient,
		boolean enableCloudClient,
		boolean enableSmtpClient,
		boolean enablePersistenceClient)
	{
		super();
		
		this.enableMqttClient        = enableMqttClient;
		this.enableCoapServer        = enableCoapClient;
		this.enableCloudClient       = enableCloudClient;
		this.enableSmtpClient        = enableSmtpClient;
		this.enablePersistenceClient = enablePersistenceClient;
		
		initManager();
	}
	
	
	// public methods
	
	@Override
	public boolean handleActuatorCommandResponse(ResourceNameEnum resourceName, ActuatorData data)
	{
		if (data == null) {
			_Logger.warning("Actuator response is null. Ignoring.");
			return false;
		}
		
		_Logger.info("Handling actuator response: " + data.getName());
		
		if (data.hasError()) {
			_Logger.warning("Error flag set for ActuatorData instance.");
		}
		
		this.handleIncomingDataAnalysis(resourceName, data);
		
		return true;
	}

	@Override
	public boolean handleActuatorCommandRequest(ResourceNameEnum resourceName, ActuatorData data)
	{
		if (data == null) {
			_Logger.warning("Actuator request is null. Ignoring.");
			return false;
		}
		
		_Logger.info("Handling actuator request: " + data.getName());
		
		return true;
	}

	@Override
	public boolean handleIncomingMessage(ResourceNameEnum resourceName, String msg)
	{
		if (msg == null || msg.trim().isEmpty()) {
			_Logger.warning("Incoming message is null or empty. Ignoring.");
			return false;
		}
		
		_Logger.info("Handling incoming generic message from " + resourceName + ": " + msg);
		
		return true;
	}

	@Override
	public boolean handleSensorMessage(ResourceNameEnum resourceName, SensorData data)
	{
		if (data == null) {
			_Logger.warning("Sensor message is null. Ignoring.");
			return false;
		}
		
		_Logger.fine("Handling sensor message: " + data.getName());
		
		if (data.hasError()) {
			_Logger.warning("Error flag set for SensorData instance.");
		}
		
		String jsonData = DataUtil.getInstance().sensorDataToJson(data);
		
		_Logger.fine("JSON [SensorData] -> " + jsonData);
		
		this.handleUpstreamTransmission(resourceName, jsonData, ConfigConst.DEFAULT_QOS);
		
		return true;
	}

	@Override
	public boolean handleSystemPerformanceMessage(ResourceNameEnum resourceName, SystemPerformanceData data)
	{
		if (data == null) {
			_Logger.warning("System performance message is null. Ignoring.");
			return false;
		}
		
		_Logger.info("Handling system performance message: " + data.getName());
		
		if (data.hasError()) {
			_Logger.warning("Error flag set for SystemPerformanceData instance.");
		}
		
		return true;
	}
	
	/**
	 * Stores the listener that delivers actuator commands to the CDA. With the
	 * CoAP server enabled, this is the observable ActuatorCmd resource handler,
	 * registered by CoapServerGateway when it creates its resources.
	 *
	 * @param name The name of the listener (e.g. its resource name). Not used yet:
	 * a single listener is kept, but several could be kept in a map by name.
	 * @param listener The listener to store. Ignored if null.
	 */
	@Override
	public void setActuatorDataListener(String name, IActuatorDataListener listener)
	{
		if (listener != null) {
			this.actuatorDataListener = listener;

			_Logger.info("Actuator data listener set: " + name);
		}
	}
	
	public void startManager()
	{
		_Logger.info("Starting DeviceDataManager...");

		// connect first, so the client is ready before any data starts flowing
		if (this.mqttClient != null) {
			if (this.mqttClient.connectClient()) {
				for (ResourceNameEnum topic : CDA_UPSTREAM_TOPICS) {
					this.mqttClient.subscribeToTopic(topic, ConfigConst.DEFAULT_QOS);
				}

				_Logger.info("MQTT client connection started.");
			} else {
				_Logger.severe("MQTT client did not connect. Not subscribing to CDA topics.");
			}
		}

		if (this.coapServer != null && ! this.coapServer.startServer()) {
			_Logger.severe("CoAP server did not start. The CDA cannot reach the GDA over CoAP.");
		}

		if (this.sysPerfMgr != null) {
			this.sysPerfMgr.startManager();
		}
	}

	public void stopManager()
	{
		_Logger.info("Stopping DeviceDataManager...");

		if (this.sysPerfMgr != null) {
			this.sysPerfMgr.stopManager();
		}

		// unsubscribe while the connection is still open, then disconnect
		if (this.mqttClient != null) {
			for (ResourceNameEnum topic : CDA_UPSTREAM_TOPICS) {
				this.mqttClient.unsubscribeFromTopic(topic);
			}

			if (this.mqttClient.disconnectClient()) {
				_Logger.info("MQTT client connection stopped.");
			}
		}

		if (this.coapServer != null) {
			this.coapServer.stopServer();
		}
	}

	
	// private methods
	
	/**
	 * Initializes the enabled connections. This will NOT start them, but only create the
	 * instances that will be used in the {@link #startManager() and #stopManager()) methods.
	 * 
	 */
	private void initManager()
	{
		this.enableSystemPerf =
			ConfigUtil.getInstance().getBoolean(ConfigConst.GATEWAY_DEVICE, ConfigConst.ENABLE_SYSTEM_PERF_KEY);
		
		if (this.enableSystemPerf) {
			this.sysPerfMgr = new SystemPerformanceManager();
			this.sysPerfMgr.setDataMessageListener(this);
		}
		
		if (this.enableMqttClient) {
			// the GDA's own client uses its location ID as a stable, unique MQTT client ID
			String mqttClientID =
				ConfigUtil.getInstance().getProperty(ConfigConst.GATEWAY_DEVICE, ConfigConst.DEVICE_LOCATION_ID_KEY);

			this.mqttClient = new MqttClientConnector(mqttClientID);
			this.mqttClient.setDataMessageListener(this);

			_Logger.info("MQTT client enabled.");
		}
		
		if (this.enableCoapServer) {
			// NOTE: the gateway registers its actuator command handler with this
			// manager through setActuatorDataListener() while it is being created
			this.coapServer = new CoapServerGateway(this);

			_Logger.info("CoAP server enabled.");
		}
		
		if (this.enableCloudClient) {
			_Logger.info("Cloud client enabled. Connection will be added in a later lab module.");
		}
		
		if (this.enablePersistenceClient) {
			_Logger.info("Persistence client enabled. Connection will be added in a later lab module.");
		}
	}
	
	private void handleIncomingDataAnalysis(ResourceNameEnum resourceName, ActuatorData data)
	{
		_Logger.info("Analyzing incoming actuator data from " + resourceName + ": " + data.getName());
	}
	
	private void handleUpstreamTransmission(ResourceNameEnum resourceName, String jsonData, int qos)
	{
		_Logger.fine("Upstream transmission for " + resourceName + " (QoS " + qos + "): " + jsonData);
	}
	
}
