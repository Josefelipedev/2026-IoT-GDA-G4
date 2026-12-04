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

package programmingtheiot.gda.connection;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.Properties;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.net.ssl.SSLSocketFactory;

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.IMqttMessageListener;
import org.eclipse.paho.client.mqttv3.MqttAsyncClient;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.MqttSecurityException;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import programmingtheiot.common.ConfigConst;
import programmingtheiot.common.ConfigUtil;
import programmingtheiot.common.IDataMessageListener;
import programmingtheiot.common.ResourceNameEnum;
import programmingtheiot.common.SimpleCertManagementUtil;

import programmingtheiot.data.ActuatorData;
import programmingtheiot.data.DataUtil;
import programmingtheiot.data.SensorData;
import programmingtheiot.data.SystemPerformanceData;

/**
 * MQTT pub/sub client for the GDA, acting as an adapter to the
 * asynchronous Eclipse Paho Java client (MqttAsyncClient), so the GDA can
 * receive CDA messages while it publishes actuator commands.
 *
 */
public class MqttClientConnector implements IPubSubClient, MqttCallbackExtended
{
	// static

	private static final Logger _Logger =
		Logger.getLogger(MqttClientConnector.class.getName());

	// QoS for the CDA topics the GDA subscribes to as soon as it connects
	private static final int CDA_SUBSCRIPTION_QOS = 1;

	// how long connect / disconnect wait for the broker before giving up
	private static final long CONNECTION_TIMEOUT_MILLIS = 10000L;

	// QoS 1 / 2 publishes the async client keeps in flight (paho's default is 10)
	private static final int  MAX_INFLIGHT_MSGS = 1000;

	// how long a publish waits for a free in-flight slot before giving up
	private static final long PUBLISH_TIMEOUT_MILLIS = 5000L;

	// params

	private MqttAsyncClient      mqttClient      = null;
	private MqttConnectOptions   connOpts        = null;
	private MemoryPersistence    persistence     = null;
	private IDataMessageListener dataMsgListener = null;
	private IConnectionListener  connListener    = null;

	private String  clientID          = null;
	private String  brokerAddr        = null;
	private String  host              = ConfigConst.DEFAULT_HOST;
	private String  protocol          = ConfigConst.DEFAULT_MQTT_PROTOCOL;
	private int     port              = ConfigConst.DEFAULT_MQTT_PORT;
	private int     brokerKeepAlive   = ConfigConst.DEFAULT_KEEP_ALIVE;
	private String  pemFileName       = null;
	private boolean enableEncryption  = false;
	private boolean useCleanSession   = false;
	private boolean enableAutoReconnect = true;

	// maintained by the connection callbacks
	private volatile boolean isConnected = false;

	// constructors

	/**
	 * Default. Uses a generated, unique client ID, so several clients
	 * (e.g. the GDA and a test) can connect to the broker at the same time.
	 *
	 */
	public MqttClientConnector()
	{
		this(null);
	}

	/**
	 * Constructor.
	 *
	 * @param clientID The client ID to use with the broker. If null or blank, a
	 * unique ID is generated. If set, it MUST be unique: the broker disconnects
	 * the older of two clients with the same ID, and with auto-reconnect enabled
	 * both clients would keep knocking each other off.
	 */
	public MqttClientConnector(String clientID)
	{
		super();

		// NOTE: the paho Java client requires a client ID; a caller that needs a
		// stable identity, such as DeviceDataManager, passes one
		boolean hasStableClientID = (clientID != null && ! clientID.isBlank());

		this.clientID = (hasStableClientID ? clientID : MqttAsyncClient.generateClientId());

		// NOTE: with a stable client ID, a persistent session (clean session
		// 'false') lets the broker keep this client's subscriptions across a
		// reconnect; a generated ID changes on every run, so its session would
		// only be left behind on the broker, and clean session must be 'true'
		this.useCleanSession = ! hasStableClientID;

		initClientParameters(ConfigConst.MQTT_GATEWAY_SERVICE);
	}


	// public methods

	@Override
	public boolean connectClient()
	{
		try {
			if (this.mqttClient == null) {
				this.mqttClient = new MqttAsyncClient(this.brokerAddr, this.clientID, this.persistence);
				this.mqttClient.setCallback(this);
			}

			if (! this.mqttClient.isConnected()) {
				_Logger.info("MQTT client connecting to broker: " + this.brokerAddr);

				// wait for the broker's CONNACK, so callers can publish right away;
				// connectComplete() runs once the connection is up
				this.mqttClient.connect(this.connOpts).waitForCompletion(CONNECTION_TIMEOUT_MILLIS);

				// connectComplete() runs on paho's callback thread and may not have
				// run yet, so set the flag here too
				this.isConnected = this.mqttClient.isConnected();

				return this.isConnected;
			} else {
				_Logger.warning("MQTT client already connected to broker: " + this.brokerAddr);
			}
		} catch (MqttSecurityException e) {
			_Logger.log(Level.SEVERE, "MQTT broker refused the connection (security): " + this.brokerAddr, e);
		} catch (MqttException e) {
			_Logger.log(Level.SEVERE, "Failed to connect MQTT client to broker: " + this.brokerAddr, e);
		}

		return false;
	}

	@Override
	public boolean disconnectClient()
	{
		try {
			if (this.mqttClient != null) {
				if (this.mqttClient.isConnected()) {
					_Logger.info("Disconnecting MQTT client from broker: " + this.brokerAddr);

					this.mqttClient.disconnect().waitForCompletion(CONNECTION_TIMEOUT_MILLIS);
					this.isConnected = false;

					// connectionLost() is not called for a requested disconnect
					if (this.connListener != null) {
						this.connListener.onDisconnect();
					}

					return true;
				} else {
					_Logger.warning("MQTT client not connected to broker: " + this.brokerAddr);
				}
			} else {
				_Logger.warning("MQTT client not yet initialized. Ignoring disconnect.");
			}
		} catch (MqttException e) {
			_Logger.log(Level.SEVERE, "Failed to disconnect MQTT client from broker: " + this.brokerAddr, e);
		}

		return false;
	}

	public boolean isConnected()
	{
		return (this.mqttClient != null && this.isConnected && this.mqttClient.isConnected());
	}

	@Override
	public boolean publishMessage(ResourceNameEnum topicName, String msg, int qos)
	{
		if (topicName == null) {
			_Logger.warning("No topic specified. Ignoring publish.");
			return false;
		}

		if (msg == null || msg.isEmpty()) {
			_Logger.warning("No message specified. Ignoring publish to topic: " + topicName.getResourceName());
			return false;
		}

		if (qos < 0 || qos > 2) {
			qos = ConfigConst.DEFAULT_QOS;
		}

		if (! isConnected()) {
			_Logger.warning("No connection to broker. Ignoring publish to topic: " + topicName.getResourceName());
			return false;
		}

		try {
			MqttMessage mqttMsg = new MqttMessage(msg.getBytes(StandardCharsets.UTF_8));
			mqttMsg.setQos(qos);

			_Logger.fine("Publishing message to topic: " + topicName.getResourceName() + " (QoS " + qos + ")");

			// the async client returns at once; deliveryComplete() runs when the QoS handshake finishes.
			// When too many QoS 1 / 2 publishes are in flight, paho rejects the publish, so wait
			// briefly for a free slot instead of dropping the message
			long deadline = System.currentTimeMillis() + PUBLISH_TIMEOUT_MILLIS;

			while (true) {
				try {
					this.mqttClient.publish(topicName.getResourceName(), mqttMsg);

					return true;
				} catch (MqttException e) {
					if (e.getReasonCode() != MqttException.REASON_CODE_MAX_INFLIGHT ||
						System.currentTimeMillis() >= deadline)
					{
						throw e;
					}

					Thread.sleep(1L);
				}
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();

			_Logger.warning("Interrupted while waiting to publish to topic: " + topicName.getResourceName());
		} catch (MqttException e) {
			_Logger.log(Level.SEVERE, "Failed to publish MQTT message to topic: " + topicName.getResourceName(), e);
		}

		return false;
	}

	@Override
	public boolean subscribeToTopic(ResourceNameEnum topicName, int qos)
	{
		if (topicName == null) {
			_Logger.warning("No topic specified. Ignoring subscribe.");
			return false;
		}

		if (qos < 0 || qos > 2) {
			qos = ConfigConst.DEFAULT_QOS;
		}

		if (! isConnected()) {
			_Logger.warning("No connection to broker. Ignoring subscribe to topic: " + topicName.getResourceName());
			return false;
		}

		try {
			_Logger.info("Subscribing to topic: " + topicName.getResourceName() + " (QoS " + qos + ")");

			// incoming messages on this topic are passed to messageArrived()
			this.mqttClient.subscribe(topicName.getResourceName(), qos).waitForCompletion(CONNECTION_TIMEOUT_MILLIS);

			return true;
		} catch (MqttException e) {
			_Logger.log(Level.SEVERE, "Failed to subscribe to topic: " + topicName.getResourceName(), e);
		}

		return false;
	}

	@Override
	public boolean unsubscribeFromTopic(ResourceNameEnum topicName)
	{
		if (topicName == null) {
			_Logger.warning("No topic specified. Ignoring unsubscribe.");
			return false;
		}

		if (! isConnected()) {
			_Logger.warning("No connection to broker. Ignoring unsubscribe from topic: " + topicName.getResourceName());
			return false;
		}

		try {
			_Logger.info("Unsubscribing from topic: " + topicName.getResourceName());

			this.mqttClient.unsubscribe(topicName.getResourceName()).waitForCompletion(CONNECTION_TIMEOUT_MILLIS);

			return true;
		} catch (MqttException e) {
			_Logger.log(Level.SEVERE, "Failed to unsubscribe from topic: " + topicName.getResourceName(), e);
		}

		return false;
	}

	@Override
	public boolean setConnectionListener(IConnectionListener listener)
	{
		if (listener != null) {
			this.connListener = listener;

			return true;
		}

		return false;
	}

	@Override
	public boolean setDataMessageListener(IDataMessageListener listener)
	{
		if (listener != null) {
			this.dataMsgListener = listener;

			return true;
		}

		return false;
	}

	// callbacks

	@Override
	public void connectComplete(boolean reconnect, String serverURI)
	{
		this.isConnected = true;

		_Logger.info("MQTT connection successful (is reconnect = " + reconnect + "). Broker: " + serverURI);

		// subscribe here, so a reconnect subscribes again; each topic gets its own
		// listener, which converts the payload and passes it to the data message listener
		//
		// NOTE: this runs on paho's callback thread, so don't wait on the tokens here:
		// paho can't complete them while its callback thread is blocked
		subscribeToCdaTopic(
			ResourceNameEnum.CDA_ACTUATOR_RESPONSE_RESOURCE,
			new ActuatorResponseMessageListener(ResourceNameEnum.CDA_ACTUATOR_RESPONSE_RESOURCE));

		subscribeToCdaTopic(
			ResourceNameEnum.CDA_SENSOR_MSG_RESOURCE,
			new SensorDataMessageListener(ResourceNameEnum.CDA_SENSOR_MSG_RESOURCE));

		subscribeToCdaTopic(
			ResourceNameEnum.CDA_SYSTEM_PERF_MSG_RESOURCE,
			new SystemPerformanceDataMessageListener(ResourceNameEnum.CDA_SYSTEM_PERF_MSG_RESOURCE));

		if (this.connListener != null) {
			this.connListener.onConnect();
		}
	}

	@Override
	public void connectionLost(Throwable t)
	{
		this.isConnected = false;

		_Logger.log(Level.WARNING, "Lost connection to MQTT broker: " + this.brokerAddr, t);

		if (this.connListener != null) {
			this.connListener.onDisconnect();
		}
	}

	@Override
	public void deliveryComplete(IMqttDeliveryToken token)
	{
		_Logger.fine("Delivered MQTT message with ID: " + token.getMessageId());
	}

	@Override
	public void messageArrived(String topic, MqttMessage msg) throws Exception
	{
		// NOTE: an exception thrown from here makes paho close the connection,
		// so keep this callback free of anything that can throw
		String payload = new String(msg.getPayload(), StandardCharsets.UTF_8);

		_Logger.info(
			"MQTT message received. Topic: " + topic + ", ID: " + msg.getId() +
			", QoS: " + msg.getQos() + ", payload: " + payload);
	}


	// private methods

	/**
	 * Subscribes to a CDA topic with a dedicated message listener, without
	 * waiting for the broker's SUBACK.
	 *
	 * @param resource The CDA topic.
	 * @param listener The listener for messages on that topic.
	 */
	private void subscribeToCdaTopic(ResourceNameEnum resource, IMqttMessageListener listener)
	{
		try {
			_Logger.info("Subscribing to CDA topic: " + resource.getResourceName() + " (QoS " + CDA_SUBSCRIPTION_QOS + ")");

			this.mqttClient.subscribe(resource.getResourceName(), CDA_SUBSCRIPTION_QOS, listener);
		} catch (MqttException e) {
			_Logger.log(Level.WARNING, "Failed to subscribe to CDA topic: " + resource.getResourceName(), e);
		}
	}

	/**
	 * Called by the constructor to set the MQTT client parameters to be used for the connection.
	 *
	 * @param configSectionName The name of the configuration section to use for
	 * the MQTT client configuration parameters.
	 */
	private void initClientParameters(String configSectionName)
	{
		ConfigUtil configUtil = ConfigUtil.getInstance();

		this.host =
			configUtil.getProperty(
				configSectionName, ConfigConst.HOST_KEY, ConfigConst.DEFAULT_HOST);

		this.port =
			configUtil.getInteger(
				configSectionName, ConfigConst.PORT_KEY, ConfigConst.DEFAULT_MQTT_PORT);

		this.brokerKeepAlive =
			configUtil.getInteger(
				configSectionName, ConfigConst.KEEP_ALIVE_KEY, ConfigConst.DEFAULT_KEEP_ALIVE);

		this.enableEncryption =
			configUtil.getBoolean(
				configSectionName, ConfigConst.ENABLE_CRYPT_KEY);

		this.pemFileName =
			configUtil.getProperty(
				configSectionName, ConfigConst.CERT_FILE_KEY);

		// these are specific to the MQTT connection which will be used during connect
		this.persistence = new MemoryPersistence();
		this.connOpts    = new MqttConnectOptions();

		this.connOpts.setKeepAliveInterval(this.brokerKeepAlive);
		this.connOpts.setCleanSession(this.useCleanSession);
		this.connOpts.setMaxInflight(MAX_INFLIGHT_MSGS);

		// NOTE: auto-reconnect can be a useful connection recovery feature
		this.connOpts.setAutomaticReconnect(this.enableAutoReconnect);

		// credentials are optional: only used when the broker requires them
		if (configUtil.getBoolean(configSectionName, ConfigConst.ENABLE_AUTH_KEY)) {
			initCredentialConnectionParameters(configSectionName);
		}

		// switches to the secure protocol and port, or keeps the plain ones on failure
		if (this.enableEncryption) {
			initSecureConnectionParameters(configSectionName);
		}

		// NOTE: URL does not have a protocol handler for "tcp",
		// so we need to construct the URL manually
		this.brokerAddr = this.protocol + "://" + this.host + ":" + this.port;

		_Logger.info("MQTT client ID:   " + this.clientID);
		_Logger.info("MQTT broker:      " + this.brokerAddr);
		_Logger.info("MQTT keep alive:  " + this.brokerKeepAlive);
		_Logger.info("MQTT TLS enabled: " + this.enableEncryption);
	}

	/**
	 * Called by {@link #initClientParameters(String)} to load credentials.
	 *
	 * @param configSectionName The name of the configuration section to use for
	 * the MQTT client configuration parameters.
	 */
	private void initCredentialConnectionParameters(String configSectionName)
	{
		ConfigUtil configUtil = ConfigUtil.getInstance();

		try {
			_Logger.info("Checking if credentials file exists and is loadable...");

			Properties props = configUtil.getCredentials(configSectionName);

			if (props == null) {
				_Logger.warning("No credentials loaded for section: " + configSectionName + ". Connecting without them.");
				return;
			}

			String userName = props.getProperty(ConfigConst.USER_NAME_TOKEN_KEY, "");
			String password = props.getProperty(ConfigConst.USER_AUTH_TOKEN_KEY, "");

			if (userName.isEmpty()) {
				_Logger.warning("Credentials file has no user name. Connecting without credentials.");
				return;
			}

			this.connOpts.setUserName(userName);
			this.connOpts.setPassword(password.toCharArray());

			_Logger.info("Credentials now set.");
		} catch (Exception e) {
			_Logger.log(Level.WARNING, "Credential file non-existent or invalid. Disabling auth requirement.", e);
		}
	}

	/**
	 * Called by {@link #initClientParameters(String)} to enable encryption.
	 *
	 * @param configSectionName The name of the configuration section to use for
	 * the MQTT client configuration parameters.
	 */
	private void initSecureConnectionParameters(String configSectionName)
	{
		ConfigUtil configUtil = ConfigUtil.getInstance();

		try {
			_Logger.info("Configuring TLS...");

			if (this.pemFileName == null || ! new File(this.pemFileName).isFile()) {
				throw new IllegalStateException("CA certificate file not found: " + this.pemFileName);
			}

			SSLSocketFactory sslFactory =
				SimpleCertManagementUtil.getInstance().loadCertificate(this.pemFileName);

			if (sslFactory == null) {
				throw new IllegalStateException("Failed to load CA certificate: " + this.pemFileName);
			}

			this.connOpts.setSocketFactory(sslFactory);

			// override current config parameters
			this.port =
				configUtil.getInteger(
					configSectionName, ConfigConst.SECURE_PORT_KEY, ConfigConst.DEFAULT_MQTT_SECURE_PORT);

			this.protocol = ConfigConst.DEFAULT_MQTT_SECURE_PROTOCOL;

			_Logger.info("TLS enabled.");
		} catch (Exception e) {
			_Logger.log(Level.SEVERE, "TLS setup failed. Using plain connection on port " + this.port + ".", e);

			this.enableEncryption = false;
		}
	}

	// inner classes

	/**
	 * Base listener for one CDA topic. Subclasses convert the JSON payload and
	 * call the matching {@link IDataMessageListener} callback.
	 * <p>
	 * NOTE: an exception thrown from messageArrived() makes paho close the
	 * connection, so every failure is caught and logged here.
	 */
	private abstract class CdaMessageListener implements IMqttMessageListener
	{
		protected final ResourceNameEnum resource;

		CdaMessageListener(ResourceNameEnum resource)
		{
			this.resource = resource;
		}

		@Override
		public void messageArrived(String topic, MqttMessage message)
		{
			if (dataMsgListener == null) {
				_Logger.warning("No data message listener set. Dropping message from topic: " + topic);
				return;
			}

			try {
				String jsonData = new String(message.getPayload(), StandardCharsets.UTF_8);

				_Logger.fine("Received message on topic " + topic + ": " + jsonData);

				handleMessage(jsonData);
			} catch (Exception e) {
				_Logger.log(Level.WARNING, "Failed to process message from topic: " + topic, e);
			}
		}

		protected abstract void handleMessage(String jsonData);
	}

	private class ActuatorResponseMessageListener extends CdaMessageListener
	{
		ActuatorResponseMessageListener(ResourceNameEnum resource)
		{
			super(resource);
		}

		@Override
		protected void handleMessage(String jsonData)
		{
			ActuatorData data = DataUtil.getInstance().jsonToActuatorData(jsonData);

			dataMsgListener.handleActuatorCommandResponse(this.resource, data);
		}
	}

	private class SensorDataMessageListener extends CdaMessageListener
	{
		SensorDataMessageListener(ResourceNameEnum resource)
		{
			super(resource);
		}

		@Override
		protected void handleMessage(String jsonData)
		{
			SensorData data = DataUtil.getInstance().jsonToSensorData(jsonData);

			dataMsgListener.handleSensorMessage(this.resource, data);
		}
	}

	private class SystemPerformanceDataMessageListener extends CdaMessageListener
	{
		SystemPerformanceDataMessageListener(ResourceNameEnum resource)
		{
			super(resource);
		}

		@Override
		protected void handleMessage(String jsonData)
		{
			SystemPerformanceData data = DataUtil.getInstance().jsonToSystemPerformanceData(jsonData);

			dataMsgListener.handleSystemPerformanceMessage(this.resource, data);
		}
	}
}
