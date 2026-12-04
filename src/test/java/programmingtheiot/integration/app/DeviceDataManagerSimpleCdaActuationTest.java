/**
 * This class is part of the Programming the Internet of Things
 * project, and is available via the MIT License, which can be
 * found in the LICENSE file at the top level of this repository.
 */

package programmingtheiot.integration.app;

import static org.junit.Assert.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Logger;

import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import programmingtheiot.common.ConfigConst;
import programmingtheiot.common.ConfigUtil;
import programmingtheiot.common.ResourceNameEnum;
import programmingtheiot.data.ActuatorData;
import programmingtheiot.data.DataUtil;
import programmingtheiot.data.SensorData;
import programmingtheiot.gda.app.DeviceDataManager;

/**
 * Integration test for the GDA humidity analysis (PIOT-GDA-10-003).
 * <p>
 * Feeds humidity readings to {@link DeviceDataManager} and checks, with a
 * separate MQTT subscriber, that humidifier ON / OFF commands are published
 * to the CDA once humidity stays out of range for longer than
 * 'humidityMaxTimePastThreshold'.
 * <p>
 * NOTE: requires the MQTT broker configured in PiotConfig.props to be running.
 */
public class DeviceDataManagerSimpleCdaActuationTest
{
	// static

	private static final Logger _Logger =
		Logger.getLogger(DeviceDataManagerSimpleCdaActuationTest.class.getName());

	private static final String CDA_LOCATION_ID = "constraineddevice001";

	// member var's

	private DeviceDataManager  devDataMgr   = null;
	private MqttClient         cmdObserver  = null;
	private List<ActuatorData> receivedCmds = new CopyOnWriteArrayList<>();

	private int   timeThresholdSecs = 0;
	private float humidityFloor     = 0.0f;
	private float humidityCeiling   = 0.0f;


	// test setup methods

	@Before
	public void setUp() throws Exception
	{
		ConfigUtil configUtil = ConfigUtil.getInstance();

		this.timeThresholdSecs =
			configUtil.getInteger(ConfigConst.GATEWAY_DEVICE, ConfigConst.HUMIDITY_MAX_TIME_PAST_THRESHOLD, 300);
		this.humidityFloor =
			configUtil.getFloat(ConfigConst.GATEWAY_DEVICE, ConfigConst.TRIGGER_HUMIDIFIER_FLOOR, 30.0f);
		this.humidityCeiling =
			configUtil.getFloat(ConfigConst.GATEWAY_DEVICE, ConfigConst.TRIGGER_HUMIDIFIER_CEILING, 50.0f);

		// plays the CDA: records every actuator command the GDA publishes
		String brokerAddr =
			ConfigConst.DEFAULT_MQTT_PROTOCOL + "://" +
			configUtil.getProperty(ConfigConst.MQTT_GATEWAY_SERVICE, ConfigConst.HOST_KEY, ConfigConst.DEFAULT_HOST) + ":" +
			configUtil.getInteger(ConfigConst.MQTT_GATEWAY_SERVICE, ConfigConst.PORT_KEY, ConfigConst.DEFAULT_MQTT_PORT);

		this.cmdObserver = new MqttClient(brokerAddr, MqttClient.generateClientId(), new MemoryPersistence());
		this.cmdObserver.connect();
		this.cmdObserver.subscribe(
			ResourceNameEnum.CDA_ACTUATOR_CMD_RESOURCE.getResourceName(), 1,
			(topic, msg) -> {
				String json = new String(msg.getPayload(), StandardCharsets.UTF_8);

				_Logger.info("Actuator command published to the CDA: " + json);

				this.receivedCmds.add(DataUtil.getInstance().jsonToActuatorData(json));
			});

		// MQTT only: the CoAP server isn't needed for this test
		this.devDataMgr = new DeviceDataManager(true, false, false, false, false);
		this.devDataMgr.startManager();
	}

	@After
	public void tearDown() throws Exception
	{
		this.devDataMgr.stopManager();

		this.cmdObserver.disconnect();
		this.cmdObserver.close();
	}


	// test methods

	@Test
	public void testSendActuationEventsToCda() throws Exception
	{
		// low humidity, but not for long enough: no command yet
		sendHumidity(this.humidityFloor - 10.0f);
		Thread.sleep(2000L);
		sendHumidity(this.humidityFloor - 10.0f);
		Thread.sleep(1000L);

		assertTrue("No command expected before the time threshold", this.receivedCmds.isEmpty());

		// still low after the threshold: humidifier ON
		Thread.sleep((this.timeThresholdSecs + 1) * 1000L);
		sendHumidity(this.humidityFloor - 10.0f);

		ActuatorData onCmd = waitForCommand(1);

		assertEquals(ConfigConst.HUMIDIFIER_ACTUATOR_TYPE, onCmd.getTypeID());
		assertEquals(ConfigConst.ON_COMMAND, onCmd.getCommand());
		assertEquals(CDA_LOCATION_ID, onCmd.getLocationID());
		assertFalse(onCmd.isResponseFlagEnabled());

		// back in range resets the timer; then high for longer than the threshold: humidifier OFF
		sendHumidity((this.humidityFloor + this.humidityCeiling) / 2.0f);
		sendHumidity(this.humidityCeiling + 10.0f);
		Thread.sleep((this.timeThresholdSecs + 1) * 1000L);
		sendHumidity(this.humidityCeiling + 10.0f);

		ActuatorData offCmd = waitForCommand(2);

		assertEquals(ConfigConst.HUMIDIFIER_ACTUATOR_TYPE, offCmd.getTypeID());
		assertEquals(ConfigConst.OFF_COMMAND, offCmd.getCommand());

		// the same OFF command isn't sent twice
		Thread.sleep((this.timeThresholdSecs + 1) * 1000L);
		sendHumidity(this.humidityCeiling + 10.0f);
		Thread.sleep(2000L);

		assertEquals(2, this.receivedCmds.size());
	}


	// private methods

	private void sendHumidity(float value)
	{
		SensorData data = new SensorData(ConfigConst.HUMIDITY_SENSOR_TYPE);
		data.setName("HumiditySensor");
		data.setLocationID(CDA_LOCATION_ID);
		data.setValue(value);

		assertTrue(this.devDataMgr.handleSensorMessage(ResourceNameEnum.CDA_SENSOR_MSG_RESOURCE, data));
	}

	private ActuatorData waitForCommand(int count) throws InterruptedException
	{
		for (int i = 0; i < 50 && this.receivedCmds.size() < count; i++) {
			Thread.sleep(100L);
		}

		assertEquals(count, this.receivedCmds.size());

		return this.receivedCmds.get(count - 1);
	}
}
