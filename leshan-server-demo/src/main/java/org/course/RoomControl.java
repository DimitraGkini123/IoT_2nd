/*
 *  Extension to leshan-server-demo for application code.
 */

//server code : decides and sends write/read/observer requests.
package org.course;


import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Set;
import java.io.PrintWriter;

import org.eclipse.leshan.server.californium.LeshanServer;
import org.eclipse.leshan.server.registration.Registration;
import org.eclipse.leshan.core.response.WriteResponse;
import org.eclipse.leshan.core.response.ReadResponse;
import org.eclipse.leshan.core.response.ObserveResponse;
import org.eclipse.leshan.core.request.WriteRequest;
import org.eclipse.leshan.core.request.ReadRequest;
import org.eclipse.leshan.core.request.ObserveRequest;
import org.eclipse.leshan.core.request.WriteRequest.Mode;
import org.eclipse.leshan.core.node.LwM2mResource;
import org.eclipse.leshan.core.node.LwM2mPath;
import org.eclipse.leshan.core.observation.SingleObservation;


public class RoomControl {
    
    //
    // Static reference to the server.
    //
    private static LeshanServer lwServer;

    //
    // 2IMN15:  TODO  : fill in
	// Declare variables to keep track of the state of the room.
    private static Map <String, Integer> peakPowerMap; // needed on deregistration: the luminaire can no longer be read
	private static Map <String, Registration> luminaires; // same path on every luminaire; the Registration says which client
	private static int maxPeakRoomPower;
	private static int powerBudget ; // -1 = no budget received yet
	private static boolean presence; // remembered for luminaires that register later
	private static String roomName;
    

    public static void Initialize(LeshanServer server)
    {
	// Register the LWM2M server object for future use
	lwServer = server;

	// 2IMN15:  TODO  : fill in
	peakPowerMap = new HashMap<>();
	luminaires = new HashMap<>();
	maxPeakRoomPower = 0;
    powerBudget = -1;
	presence = false;
	roomName = "Room-1";
	// Initialize the state variables.

    }

    //
    // Suggested support methods:
    //
    // * set the dim level of all luminaires.
    // * set the power flag of all luminaires.
    // * show the status of the room.
	private static void showStatus() {
	System.out.println("=== Room status: " + roomName + " ===");
	System.out.println("  Luminaires:      " + peakPowerMap);
	System.out.println("  Max peak power:  " + maxPeakRoomPower + " W");
	System.out.println("  Power budget:    " + powerBudget + " W");
	System.out.println("  Presence:        " + presence);
    }

	// Scenario 2: set the power flag of all luminaires.
    private static void setPowerAll(boolean on) {
	for (Registration reg : luminaires.values()) {
	    writeBoolean(reg, Constants.LUMINAIRE_ID, 0, Constants.RES_POWER, on);
	}
    }

	// Scenario 3: dim level (%) = allowed power / maximum room power, capped at 100.
    private static int computeDimLevel() {
	if (powerBudget < 0 || maxPeakRoomPower <= 0) {
	    return 100;  // no budget, or avoid division by zero         
	}
	int dim = powerBudget * 100 / maxPeakRoomPower;   // multiply first: in int arithmetic 70/100 = 0
	if (dim > 100) {          
	    dim = 100;
	}
	if (dim < 0) {            // Error case 2: never below 0%
	dim = 0;
	}
	return dim;
    }

    // Scenario 3: set the dim level of all luminaires.
    private static void updateDimLevels() {
	int dim = computeDimLevel();
	System.out.println("Dim level of all luminaires: " + dim + "%");
	for (Registration reg : luminaires.values()) {    
	    writeInteger(reg, Constants.LUMINAIRE_ID, 0, Constants.RES_DIM_LEVEL, dim);
	}
    }

    
    public static void handleRegistration(Registration registration)
    {
        // Check which objects are available.
        Map<Integer,org.eclipse.leshan.core.LwM2m.Version> supportedObject =
	    registration.getSupportedObject();

        if (supportedObject.get(Constants.PRESENCE_DETECTOR_ID) != null) {
	    System.out.println("Presence Detector");

	    // Process the registration of a new Presence Detector.
		presence = Boolean.parseBoolean(// current value; observe only reports later changes
		readString(registration, Constants.PRESENCE_DETECTOR_ID, 0, Constants.RES_PRESENCE));
	    System.out.println("Presence is " + presence);
		try {
	    ObserveRequest obRequest =            // push instead of polling the sensor
		new ObserveRequest(Constants.PRESENCE_DETECTOR_ID,
				   0,
				   Constants.RES_PRESENCE);
	    System.out.println(">>ObserveRequest created << ");
	    ObserveResponse coResponse =
		lwServer.send(registration, obRequest, 1000);
	    System.out.println(">>ObserveRequest sent << ");
	    if (coResponse == null) {
		System.out.println(">>ObserveRequest null << ");
	    }
	}
	catch (Exception e) {
	    System.out.println("Observe request failed for Presence Detector.");
	}

        }

		if (supportedObject.get(Constants.LUMINAIRE_ID) != null) {
	    System.out.println("Luminaire");
	    String ep = registration.getEndpoint();
	    // Error case 1: only LED and Halogen luminaires are accepted.
	    String type = readString(registration, Constants.LUMINAIRE_ID, 0, Constants.RES_TYPE);
	    if (!type.equals("LED") && !type.equals("Halogen")) {
		System.out.println("Luminaire " + ep + " has unknown type '" + type + "': ignored");
		writeBoolean(registration, Constants.LUMINAIRE_ID, 0, Constants.RES_POWER, false);
	    } else {
		int peak = readInteger(registration, Constants.LUMINAIRE_ID, 0, Constants.RES_PEAK_POWER); // fixed value: read once, no observe
		if (peakPowerMap.containsKey(ep)) {
		    maxPeakRoomPower -= peakPowerMap.get(ep); // re-registration: do not count it twice
		}
		peakPowerMap.put(ep, peak);
		luminaires.put(ep, registration);
		maxPeakRoomPower += peak;
		System.out.println("Luminaire " + ep + " (" + type + ") added: " + peak + " W");
		// A new luminaire follows the current presence state.
		writeBoolean(registration, Constants.LUMINAIRE_ID, 0, Constants.RES_POWER, presence);
	    }
        }

        if (supportedObject.get(Constants.DEMAND_RESPONSE_ID) != null) {
	    System.out.println("Demand Response");
	    //
	    // The registerDemandResponse() method contains example code
	    // on how handle a registration. 
	     powerBudget = registerDemandResponse(registration);
        }

		updateDimLevels();  // more max power => lower dim for all, or the budget is exceeded
		showStatus();
	//  2IMN15: don't forget to update the other luminaires.
    }
    

    public static void handleDeregistration(Registration registration)
    {
	String ep = registration.getEndpoint();
	if (peakPowerMap.containsKey(ep)) {  // only accepted luminaires change the room power
	    maxPeakRoomPower -= peakPowerMap.remove(ep); // taken from the map: the device is already leaving
	    luminaires.remove(ep);
	    System.out.println("Luminaire " + ep + " removed");
		updateDimLevels(); // less max power => remaining lights can be brighter
	}
	showStatus();
	
    }
    
       public static synchronized void handleObserveResponse(SingleObservation observation,
							  Registration registration,
							  ObserveResponse response)
    {
        if (registration != null && observation != null && response != null) {
	    LwM2mPath path = observation.getPath(); // which observed resource changed

	    // Scenario 2: presence changed -> switch all luminaires on/off.
	    if (path.getObjectId() == Constants.PRESENCE_DETECTOR_ID &&
		path.getResourceId() == Constants.RES_PRESENCE) {
		presence = (Boolean) ((LwM2mResource) response.getContent()).getValue();
		System.out.println("Presence of " + registration.getEndpoint()
				   + " changed to " + presence);
		setPowerAll(presence);
		showStatus();
	    }

	   	    // Scenario 3: new power budget -> dim all luminaires.
	    int newPowerBudget = observedDemandResponse(observation, response);
	    if (newPowerBudget != -1) { // -1 if not a budget update
		if (newPowerBudget < 0) {
		    // Error case 2: a negative budget would give a negative dim level.
		    System.out.println("Invalid power budget " + newPowerBudget + " W: ignored");
		} else {
		    powerBudget = newPowerBudget;
		    System.out.println("New power budget: " + powerBudget + " W");
		    updateDimLevels();
		    showStatus();
		}
	    }
        }
    }


    // Support functions for reading and writing resources of
    // certain types.

    // Returns the current power budget.
    private static int registerDemandResponse(Registration registration)
    {
	int powerBudget = readInteger(registration,
				      Constants.DEMAND_RESPONSE_ID,
				      0,
				      Constants.RES_TOTAL_BUDGET);
	System.out.println("Power budget is " + powerBudget);
	// Observe the total budget information for updates.
	try {
	    ObserveRequest obRequest =
		new ObserveRequest(Constants.DEMAND_RESPONSE_ID,
				   0,
				   Constants.RES_TOTAL_BUDGET);
	    System.out.println(">>ObserveRequest created << ");
	    ObserveResponse coResponse =
		lwServer.send(registration, obRequest, 1000);
	    System.out.println(">>ObserveRequest sent << ");
	    if (coResponse == null) {
		System.out.println(">>ObserveRequest null << ");
	    }
	}
	catch (Exception e) {
	    System.out.println("Observe request failed for Demand Response.");
	}
	return powerBudget;
    }

    // If the response contains a new power budget, it returns that value.
    // Otherwise, it returns -1.
    private static int observedDemandResponse(SingleObservation observation,
					      ObserveResponse response)
    {
	// Alternative code:
	// String obsRes = observation.getPath().toString();
	// if (obsRes.equals("/33002/0/30005")) 
	LwM2mPath obsPath = observation.getPath();
	if ((obsPath.getObjectId() == Constants.DEMAND_RESPONSE_ID) &&
	    (obsPath.getResourceId() == Constants.RES_TOTAL_BUDGET)) {
	    String strValue = ((LwM2mResource)response.getContent()).getValue().toString();
	    try {
		int newPowerBudget = Integer.parseInt(strValue);

		return newPowerBudget;
	    }
	    catch (Exception e) {
		System.out.println("Exception in reading demand response:" + e.getMessage());
	    }	       
	}
	return -1;
    }
    
    
    private static int readInteger(Registration registration, int objectId, int instanceId, int resourceId)
    {
        try {
	    ReadRequest request = new ReadRequest(objectId, instanceId, resourceId); //create the request
	    ReadResponse cResponse = lwServer.send(registration, request, 5000);
	    if (cResponse.isSuccess()) {
		String sValue = ((LwM2mResource)cResponse.getContent()).getValue().toString();
		try {
		    int iValue = Integer.parseInt(((LwM2mResource)cResponse.getContent()).getValue().toString());
		    return iValue;
		}
		catch (Exception e) {
		}
		float fValue = Float.parseFloat(((LwM2mResource)cResponse.getContent()).getValue().toString());
		return (int)fValue;
	    } else {
		return 0;
	    }
        }
        catch (Exception e) {
	    System.out.println(e.getMessage());
	    System.out.println("readInteger: exception");
	    return 0;
        }
    }
    
    private static String readString(Registration registration, int objectId, int instanceId, int resourceId)
    {
        try {
	    ReadRequest request = new ReadRequest(objectId, instanceId, resourceId);
	    ReadResponse cResponse = lwServer.send(registration, request, 1000);
	    if (cResponse.isSuccess()) {
		String value = ((LwM2mResource)cResponse.getContent()).getValue().toString();
		return value;
	    } else {
		return "";
	    }
        }
        catch (Exception e) {
	    System.out.println(e.getMessage());
	    System.out.println("readString: exception");
	    return "";
        }
    }
    
    private static void writeInteger(Registration registration, int objectId, int instanceId, int resourceId, int value)
    {
	try {
	    WriteRequest request = new WriteRequest(objectId, instanceId, resourceId, value);
	    WriteResponse cResponse = lwServer.send(registration, request, 1000);
	    if (cResponse.isSuccess()) {
		System.out.println("writeInteger: Success");
	    } else {
		System.out.println("writeInteger: Failed, " + cResponse.toString());
	    }
	}
	catch (Exception e) {
	    System.out.println(e.getMessage());
	    System.out.println("writeInteger: exception");
	}
    }
    
    private static void writeString(Registration registration, int objectId, int instanceId, int resourceId, String value)
    {
	try {
	    WriteRequest request = new WriteRequest(objectId, instanceId, resourceId, value);
	    WriteResponse cResponse = lwServer.send(registration, request, 1000);
	    if (cResponse.isSuccess()) {
		System.out.println("writeString: Success");
	    } else {
		System.out.println("writeString: Failed, " + cResponse.toString());
	    }
	}
	catch (Exception e) {
	    System.out.println(e.getMessage());
	    System.out.println("writeString: exception");
	}
    }
    
    private static void writeBoolean(Registration registration, int objectId, int instanceId, int resourceId, boolean value)
    {
	try {
	    WriteRequest request = new WriteRequest(objectId, instanceId, resourceId, value);
	    WriteResponse cResponse = lwServer.send(registration, request, 1000);
	    if (cResponse.isSuccess()) {
		System.out.println("writeBoolean: Success");
	    } else {
		System.out.println("writeBoolean: Failed, " + cResponse.toString());
	    }
	}
	catch (Exception e) {
	    System.out.println(e.getMessage());
	    System.out.println("writeBoolean: exception");
	}
    }
    
}
