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

import java.util.Properties;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.MqttPersistenceException;
import org.eclipse.paho.client.mqttv3.MqttSecurityException;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;

import programmingtheiot.common.ConfigConst;
import programmingtheiot.common.ConfigUtil;
import programmingtheiot.common.IDataMessageListener;
import programmingtheiot.common.ResourceNameEnum;

/**
 * MQTT pub/sub client for the GDA, acting as an adapter to the
 * synchronous Eclipse Paho Java client (MqttClient).
 *
 */
public class MqttClientConnector implements IPubSubClient, MqttCallbackExtended
{
	// static

	private static final Logger _Logger =
		Logger.getLogger(MqttClientConnector.class.getName());

	// params

	private boolean useAsyncClient = false;

	private MqttClient           mqttClient      = null;
	private MqttConnectOptions   connOpts        = null;
	private MemoryPersistence    persistence     = null;
	private IDataMessageListener dataMsgListener = null;
	private IConnectionListener  connListener    = null;

	private String  clientID        = null;
	private String  brokerAddr      = null;
	private String  host            = ConfigConst.DEFAULT_HOST;
	private String  protocol        = ConfigConst.DEFAULT_MQTT_PROTOCOL;
	private int     port            = ConfigConst.DEFAULT_MQTT_PORT;
	private int     brokerKeepAlive = ConfigConst.DEFAULT_KEEP_ALIVE;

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

		ConfigUtil configUtil = ConfigUtil.getInstance();

		this.host =
			configUtil.getProperty(
				ConfigConst.MQTT_GATEWAY_SERVICE, ConfigConst.HOST_KEY, ConfigConst.DEFAULT_HOST);

		this.port =
			configUtil.getInteger(
				ConfigConst.MQTT_GATEWAY_SERVICE, ConfigConst.PORT_KEY, ConfigConst.DEFAULT_MQTT_PORT);

		this.brokerKeepAlive =
			configUtil.getInteger(
				ConfigConst.MQTT_GATEWAY_SERVICE, ConfigConst.KEEP_ALIVE_KEY, ConfigConst.DEFAULT_KEEP_ALIVE);

		// MqttAsyncClient is needed once the GDA has to handle incoming and outgoing
		// messages at the same time; this lab module (and its tests) use MqttClient
		this.useAsyncClient =
			configUtil.getBoolean(
				ConfigConst.MQTT_GATEWAY_SERVICE, ConfigConst.USE_ASYNC_CLIENT_KEY);

		if (this.useAsyncClient) {
			_Logger.warning("Async MQTT client is not implemented yet. Using synchronous MqttClient.");
		}

		// NOTE: the paho Java client requires a client ID; a caller that needs a
		// stable identity, such as DeviceDataManager, passes one
		boolean hasStableClientID = (clientID != null && ! clientID.isBlank());

		this.clientID = (hasStableClientID ? clientID : MqttClient.generateClientId());

		// these are specific to the MQTT connection which will be used during connect
		this.persistence = new MemoryPersistence();
		this.connOpts    = new MqttConnectOptions();

		this.connOpts.setKeepAliveInterval(this.brokerKeepAlive);

		// NOTE: with a stable client ID, a persistent session (clean session
		// 'false') lets the broker keep this client's subscriptions across a
		// reconnect; a generated ID changes on every run, so its session would
		// only be left behind on the broker, and clean session must be 'true'
		this.connOpts.setCleanSession(! hasStableClientID);

		// NOTE: auto-reconnect can be a useful connection recovery feature
		this.connOpts.setAutomaticReconnect(true);

		// NOTE: URL does not have a protocol handler for "tcp",
		// so we need to construct the URL manually
		this.brokerAddr = this.protocol + "://" + this.host + ":" + this.port;

		_Logger.info("MQTT client ID:   " + this.clientID);
		_Logger.info("MQTT broker:      " + this.brokerAddr);
		_Logger.info("MQTT keep alive:  " + this.brokerKeepAlive);
	}


	// public methods

	@Override
	public boolean connectClient()
	{
		try {
			if (this.mqttClient == null) {
				this.mqttClient = new MqttClient(this.brokerAddr, this.clientID, this.persistence);
				this.mqttClient.setCallback(this);
			}

			if (! this.mqttClient.isConnected()) {
				_Logger.info("MQTT client connecting to broker: " + this.brokerAddr);

				// blocks until the broker's CONNACK arrives (or the connection fails)
				this.mqttClient.connect(this.connOpts);

				return true;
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

					this.mqttClient.disconnect();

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
		return (this.mqttClient != null && this.mqttClient.isConnected());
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

			_Logger.info("Publishing message to topic: " + topicName.getResourceName() + " (QoS " + qos + ")");

			// the synchronous client blocks until the publish completes for the given QoS
			this.mqttClient.publish(topicName.getResourceName(), mqttMsg);

			return true;
		} catch (MqttPersistenceException e) {
			_Logger.log(Level.SEVERE, "Failed to store MQTT message for topic: " + topicName.getResourceName(), e);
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

			// incoming messages on this topic are passed to messageArrived();
			// paho throws an MqttException if the broker rejects the subscription
			this.mqttClient.subscribe(topicName.getResourceName(), qos);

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

			this.mqttClient.unsubscribe(topicName.getResourceName());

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
		_Logger.info("MQTT connection successful (is reconnect = " + reconnect + "). Broker: " + serverURI);

		if (this.connListener != null) {
			this.connListener.onConnect();
		}
	}

	@Override
	public void connectionLost(Throwable t)
	{
		_Logger.log(Level.WARNING, "Lost connection to MQTT broker: " + this.brokerAddr, t);

		if (this.connListener != null) {
			this.connListener.onDisconnect();
		}
	}

	@Override
	public void deliveryComplete(IMqttDeliveryToken token)
	{
		_Logger.info("Delivered MQTT message with ID: " + token.getMessageId());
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
	 * Called by the constructor to set the MQTT client parameters to be used for the connection.
	 *
	 * @param configSectionName The name of the configuration section to use for
	 * the MQTT client configuration parameters.
	 */
	private void initClientParameters(String configSectionName)
	{
		// TODO: implement this
	}

	/**
	 * Called by {@link #initClientParameters(String)} to load credentials.
	 *
	 * @param configSectionName The name of the configuration section to use for
	 * the MQTT client configuration parameters.
	 */
	private void initCredentialConnectionParameters(String configSectionName)
	{
		// TODO: implement this
	}

	/**
	 * Called by {@link #initClientParameters(String)} to enable encryption.
	 *
	 * @param configSectionName The name of the configuration section to use for
	 * the MQTT client configuration parameters.
	 */
	private void initSecureConnectionParameters(String configSectionName)
	{
		// TODO: implement this
	}
}
