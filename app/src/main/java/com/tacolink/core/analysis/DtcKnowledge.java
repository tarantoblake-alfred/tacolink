package com.tacolink.core.analysis;

import java.util.HashMap;
import java.util.Map;

/**
 * Trouble-code knowledge for the 2009 Tacoma 4.0L (1GR-FE) with the A750F automatic: meaning, how urgent it is,
 * likely causes in rough order of likelihood on this truck, and first checks. Written from general 1GR-FE/A750F
 * service knowledge; the factory repair manual (Toyota TIS) has the authoritative test procedures.
 *
 * Row format: code | title | severity (W watch, A warning, C critical) | drive (OK, GENTLE, LIMIT, STOP) |
 * causes separated by ';' | first steps separated by ';' | parts-store search term
 */
public final class DtcKnowledge {
    private DtcKnowledge() {}

    private static final String[] ROWS = {
        // Variable valve timing / timing chain
        "P0011|Intake camshaft timing over-advanced (bank 1)|A|GENTLE|Low or old engine oil;Sticking VVT oil control valve (OCV) or clogged OCV filter screen;VVT-i cam gear;Stretched timing chain|Check oil level and condition first, change it if due;Clear the code and see if it returns;Inspect the OCV and its screen;If it returns with a rattle at start-up, have the timing chain checked|VVT oil control valve 1GR-FE",
        "P0012|Intake camshaft timing over-retarded (bank 1)|A|GENTLE|Low or old engine oil;Sticking VVT oil control valve (OCV);VVT-i cam gear;Stretched timing chain|Check oil level and condition;Inspect the OCV and its screen;Have the timing chain checked if it returns|VVT oil control valve 1GR-FE",
        "P0021|Intake camshaft timing over-advanced (bank 2)|A|GENTLE|Low or old engine oil;Sticking VVT oil control valve (OCV) bank 2;VVT-i cam gear;Stretched timing chain|Check oil level and condition;Inspect the bank 2 OCV and screen;Have the timing chain checked if it returns|VVT oil control valve 1GR-FE",
        "P0022|Intake camshaft timing over-retarded (bank 2)|A|GENTLE|Low or old engine oil;Sticking VVT oil control valve (OCV) bank 2;VVT-i cam gear;Stretched timing chain|Check oil level and condition;Inspect the bank 2 OCV and screen;Have the timing chain checked if it returns|VVT oil control valve 1GR-FE",
        "P0016|Crankshaft/camshaft position correlation (bank 1)|A|LIMIT|Stretched timing chain or worn tensioner/guides;Camshaft position sensor;Crankshaft position sensor or reluctor;Wiring|Listen for chain rattle on cold start;Check cam and crank sensor connectors;Get a timing chain inspection before long trips: a jumped chain can damage the engine|timing chain kit 1GR-FE",
        "P0018|Crankshaft/camshaft position correlation (bank 2)|A|LIMIT|Stretched timing chain or worn tensioner/guides;Camshaft position sensor;Crankshaft position sensor;Wiring|Listen for chain rattle on cold start;Check cam and crank sensor connectors;Get a timing chain inspection before long trips|timing chain kit 1GR-FE",
        // Air metering
        "P0101|Mass airflow (MAF) sensor range/performance|A|GENTLE|Dirty MAF sensor (common after oiled air filters);Air leak between the MAF and throttle body: check the snorkel joints, intake boot and clamps;Restricted or wet air filter;Failing MAF sensor|Inspect the intake tract from the snorkel head to the throttle body for leaks or loose clamps;Clean the MAF element with MAF cleaner only (no touching);Replace the air filter if dirty;If it returns, test or replace the MAF|MAF sensor cleaner",
        "P0102|MAF sensor circuit low|A|GENTLE|Unplugged or corroded MAF connector;Damaged wiring;Failed MAF sensor|Check the MAF connector and wiring;Clear the code;Replace the MAF if it returns|MAF sensor 2009 Tacoma 4.0",
        "P0103|MAF sensor circuit high|A|GENTLE|Corroded connector;Wiring short;Failed MAF sensor|Check the MAF connector and wiring;Replace the MAF if it returns|MAF sensor 2009 Tacoma 4.0",
        "P0110|Intake air temperature sensor circuit|W|OK|IAT sensor (built into the MAF);Connector or wiring|Check the MAF connector;Replace the MAF/IAT assembly if it returns|MAF sensor 2009 Tacoma 4.0",
        "P0112|Intake air temperature sensor circuit low|W|OK|IAT sensor (built into the MAF);Wiring short|Check the MAF connector and wiring|MAF sensor 2009 Tacoma 4.0",
        "P0113|Intake air temperature sensor circuit high|W|OK|IAT sensor (built into the MAF);Open wiring or unplugged connector|Check the MAF connector and wiring|MAF sensor 2009 Tacoma 4.0",
        // Cooling
        "P0115|Engine coolant temperature sensor circuit|A|GENTLE|Coolant temperature sensor;Connector or wiring|Check coolant level;Check the sensor connector;Watch the gauge: the fan and fueling depend on this sensor|coolant temperature sensor 1GR-FE",
        "P0116|Engine coolant temperature sensor range/performance|A|GENTLE|Thermostat stuck open;Coolant temperature sensor|Compare the app's coolant reading with the dash gauge;Check thermostat operation|thermostat 1GR-FE",
        "P0117|Engine coolant temperature sensor circuit low|A|GENTLE|Sensor;Wiring short to ground|Check connector and wiring|coolant temperature sensor 1GR-FE",
        "P0118|Engine coolant temperature sensor circuit high|A|GENTLE|Unplugged connector;Open wiring;Sensor|Check connector and wiring|coolant temperature sensor 1GR-FE",
        "P0125|Coolant temperature too low for closed-loop fuel control|W|OK|Thermostat stuck open;Low coolant;Coolant temperature sensor|Check coolant level when cold;Check how long the engine takes to warm up (the app tracks this);Replace the thermostat if warm-up is slow|thermostat 1GR-FE",
        "P0128|Coolant thermostat (coolant below regulating temperature)|W|OK|Thermostat stuck open (very common on these trucks);Low coolant;Coolant temperature sensor|Check coolant level when cold;Replace the thermostat and gasket, refill with Toyota Super Long Life Coolant and bleed the air out;Heater output will improve once fixed|thermostat 1GR-FE",
        // O2 and A/F sensors
        "P0136|O2 sensor circuit (bank 1 sensor 2)|W|OK|Downstream O2 sensor;Exhaust leak near the sensor;Wiring|Check for exhaust leaks;Check wiring near the exhaust and skid plates;Replace the sensor if it returns|O2 sensor downstream 2009 Tacoma 4.0",
        "P0137|O2 sensor low voltage (bank 1 sensor 2)|W|OK|Exhaust leak before the sensor;Downstream O2 sensor;Wiring|Check for exhaust leaks;Replace the sensor if it returns|O2 sensor downstream 2009 Tacoma 4.0",
        "P0138|O2 sensor high voltage (bank 1 sensor 2)|W|OK|Downstream O2 sensor;Wiring short;Running rich|Check fuel trims;Replace the sensor if it returns|O2 sensor downstream 2009 Tacoma 4.0",
        "P0139|O2 sensor slow response (bank 1 sensor 2)|W|OK|Aging downstream O2 sensor|Replace the sensor|O2 sensor downstream 2009 Tacoma 4.0",
        "P0141|O2 sensor heater circuit (bank 1 sensor 2)|W|OK|Sensor heater failed;Fuse;Wiring|Check the EFI/O2 heater fuses;Replace the sensor if the heater is open|O2 sensor downstream 2009 Tacoma 4.0",
        "P0156|O2 sensor circuit (bank 2 sensor 2)|W|OK|Downstream O2 sensor;Exhaust leak;Wiring|Check for exhaust leaks;Replace the sensor if it returns|O2 sensor downstream 2009 Tacoma 4.0",
        "P0157|O2 sensor low voltage (bank 2 sensor 2)|W|OK|Exhaust leak;Downstream O2 sensor|Check for exhaust leaks;Replace the sensor if it returns|O2 sensor downstream 2009 Tacoma 4.0",
        "P0158|O2 sensor high voltage (bank 2 sensor 2)|W|OK|Downstream O2 sensor;Running rich|Check fuel trims;Replace the sensor if it returns|O2 sensor downstream 2009 Tacoma 4.0",
        "P0161|O2 sensor heater circuit (bank 2 sensor 2)|W|OK|Sensor heater failed;Fuse;Wiring|Check fuses;Replace the sensor|O2 sensor downstream 2009 Tacoma 4.0",
        "P2195|Air/fuel sensor signal stuck lean (bank 1 sensor 1)|A|GENTLE|Aging upstream A/F sensor;Vacuum or exhaust leak;Low fuel pressure|Check fuel trims in the app: if trims are normal, suspect the sensor;Check for exhaust leaks at the manifold;Replace the A/F sensor if confirmed|air fuel ratio sensor upstream 2009 Tacoma 4.0",
        "P2196|Air/fuel sensor signal stuck rich (bank 1 sensor 1)|A|GENTLE|Aging upstream A/F sensor;Leaking injector;Fuel pressure too high|Check fuel trims;Replace the A/F sensor if confirmed|air fuel ratio sensor upstream 2009 Tacoma 4.0",
        "P2197|Air/fuel sensor signal stuck lean (bank 2 sensor 1)|A|GENTLE|Aging upstream A/F sensor;Vacuum or exhaust leak;Low fuel pressure|Check fuel trims;Check for exhaust leaks;Replace the A/F sensor if confirmed|air fuel ratio sensor upstream 2009 Tacoma 4.0",
        "P2198|Air/fuel sensor signal stuck rich (bank 2 sensor 1)|A|GENTLE|Aging upstream A/F sensor;Leaking injector|Check fuel trims;Replace the A/F sensor if confirmed|air fuel ratio sensor upstream 2009 Tacoma 4.0",
        "P0031|A/F sensor heater circuit low (bank 1 sensor 1)|W|OK|Sensor heater failed;A/F heater fuse or relay;Wiring|Check the A/F heater fuse;Replace the sensor if the heater is open|air fuel ratio sensor upstream 2009 Tacoma 4.0",
        "P0032|A/F sensor heater circuit high (bank 1 sensor 1)|W|OK|Wiring short;Sensor heater|Check wiring;Replace the sensor|air fuel ratio sensor upstream 2009 Tacoma 4.0",
        "P0051|A/F sensor heater circuit low (bank 2 sensor 1)|W|OK|Sensor heater failed;Fuse or relay;Wiring|Check the A/F heater fuse;Replace the sensor|air fuel ratio sensor upstream 2009 Tacoma 4.0",
        "P0052|A/F sensor heater circuit high (bank 2 sensor 1)|W|OK|Wiring short;Sensor heater|Check wiring;Replace the sensor|air fuel ratio sensor upstream 2009 Tacoma 4.0",
        // Fuel trim
        "P0171|System too lean (bank 1)|A|GENTLE|Air leak after the MAF: intake boot, snorkel joints, PCV hose, brake booster hose;Dirty MAF sensor;Weak fuel pump or clogged fuel filter (low pressure);Bank 1 intake gasket or injector if only bank 1 is lean|Look at the app's fuel trims: lean mostly at idle means an air leak, lean everywhere means MAF or fuel supply;Spray-test or smoke-test the intake for leaks;Clean the MAF;Have fuel pressure tested if trims stay lean under load|MAF sensor cleaner",
        "P0174|System too lean (bank 2)|A|GENTLE|Air leak after the MAF;Dirty MAF sensor;Low fuel pressure;Bank 2 intake gasket or injector if only bank 2 is lean|Look at the app's fuel trims (idle vs cruise, bank 1 vs bank 2);Smoke-test the intake;Clean the MAF;Have fuel pressure tested|MAF sensor cleaner",
        "P0172|System too rich (bank 1)|A|GENTLE|MAF reading high (contaminated element, oiled air filter);Leaking injector;Restricted air filter;Faulty A/F sensor|Check the air filter (is it an oiled type?);Clean the MAF;Check the fuel trims for both banks|MAF sensor cleaner",
        "P0175|System too rich (bank 2)|A|GENTLE|MAF reading high;Leaking injector;Restricted air filter;Faulty A/F sensor|Check the air filter;Clean the MAF;Check both banks' trims|MAF sensor cleaner",
        // Misfire
        "P0300|Random/multiple cylinder misfire|A|LIMIT|Worn spark plugs (due every 30,000 mi on this engine);Ignition coil;Vacuum leak;Low fuel pressure or bad fuel;Water in the intake after a crossing|If the check engine light is flashing, reduce load right away: misfires can overheat the catalytic converters;Check when the plugs were last changed;Check the app's per-cylinder misfire counts;Check for vacuum leaks|spark plugs K20HR-U11",
        "P0301|Cylinder 1 misfire|A|LIMIT|Spark plug;Ignition coil;Injector;Low compression|If the light is flashing, reduce load;Swap the cylinder 1 coil with another cylinder and see if the misfire follows it;Inspect the plug|ignition coil 2009 Tacoma 4.0",
        "P0302|Cylinder 2 misfire|A|LIMIT|Spark plug;Ignition coil;Injector;Low compression|If the light is flashing, reduce load;Swap the coil with another cylinder;Inspect the plug|ignition coil 2009 Tacoma 4.0",
        "P0303|Cylinder 3 misfire|A|LIMIT|Spark plug;Ignition coil;Injector;Low compression|If the light is flashing, reduce load;Swap the coil with another cylinder;Inspect the plug|ignition coil 2009 Tacoma 4.0",
        "P0304|Cylinder 4 misfire|A|LIMIT|Spark plug;Ignition coil;Injector;Low compression|If the light is flashing, reduce load;Swap the coil with another cylinder;Inspect the plug|ignition coil 2009 Tacoma 4.0",
        "P0305|Cylinder 5 misfire|A|LIMIT|Spark plug;Ignition coil;Injector;Low compression|If the light is flashing, reduce load;Swap the coil with another cylinder;Inspect the plug|ignition coil 2009 Tacoma 4.0",
        "P0306|Cylinder 6 misfire|A|LIMIT|Spark plug;Ignition coil;Injector;Low compression|If the light is flashing, reduce load;Swap the coil with another cylinder;Inspect the plug|ignition coil 2009 Tacoma 4.0",
        "P0327|Knock sensor 1 circuit low|W|GENTLE|Knock sensor or its harness (under the intake manifold);Connector corrosion|Use 87 octane or higher;Avoid heavy load until fixed: timing is pulled back as a precaution;The sensors are under the intake manifold, so plan this as a bigger job|knock sensor 1GR-FE",
        "P0328|Knock sensor 1 circuit high|W|GENTLE|Knock sensor or harness;Connector|Avoid heavy load until fixed;Plan as an intake-off job|knock sensor 1GR-FE",
        "P0332|Knock sensor 2 circuit low|W|GENTLE|Knock sensor or harness;Connector|Avoid heavy load until fixed;Plan as an intake-off job|knock sensor 1GR-FE",
        "P0333|Knock sensor 2 circuit high|W|GENTLE|Knock sensor or harness;Connector|Avoid heavy load until fixed;Plan as an intake-off job|knock sensor 1GR-FE",
        "P0335|Crankshaft position sensor circuit|C|LIMIT|Crank sensor;Connector or wiring;Damaged reluctor|The engine may stall or not restart: avoid remote trails until fixed;Check the sensor connector;Replace the sensor|crankshaft position sensor 1GR-FE",
        "P0340|Camshaft position sensor circuit (bank 1)|A|LIMIT|Cam sensor;Connector or wiring|May cause hard starting;Check connector;Replace the sensor|camshaft position sensor 1GR-FE",
        "P0345|Camshaft position sensor circuit (bank 2)|A|LIMIT|Cam sensor;Connector or wiring|May cause hard starting;Check connector;Replace the sensor|camshaft position sensor 1GR-FE",
        "P0351|Ignition coil A (cylinder 1) circuit|A|LIMIT|Ignition coil;Connector;Wiring|Check the coil connector;Swap coils to confirm;Replace the coil|ignition coil 2009 Tacoma 4.0",
        "P0352|Ignition coil B (cylinder 2) circuit|A|LIMIT|Ignition coil;Connector;Wiring|Check the coil connector;Swap coils to confirm;Replace the coil|ignition coil 2009 Tacoma 4.0",
        "P0353|Ignition coil C (cylinder 3) circuit|A|LIMIT|Ignition coil;Connector;Wiring|Check the coil connector;Swap coils to confirm;Replace the coil|ignition coil 2009 Tacoma 4.0",
        "P0354|Ignition coil D (cylinder 4) circuit|A|LIMIT|Ignition coil;Connector;Wiring|Check the coil connector;Swap coils to confirm;Replace the coil|ignition coil 2009 Tacoma 4.0",
        "P0355|Ignition coil E (cylinder 5) circuit|A|LIMIT|Ignition coil;Connector;Wiring|Check the coil connector;Swap coils to confirm;Replace the coil|ignition coil 2009 Tacoma 4.0",
        "P0356|Ignition coil F (cylinder 6) circuit|A|LIMIT|Ignition coil;Connector;Wiring|Check the coil connector;Swap coils to confirm;Replace the coil|ignition coil 2009 Tacoma 4.0",
        // Emissions
        "P0420|Catalyst efficiency below threshold (bank 1)|W|OK|Aging catalytic converter;Exhaust leak ahead of the downstream O2 sensor;Downstream O2 sensor;Past misfires that damaged the converter|Fix any misfire or fuel trim problem first;Check for exhaust leaks;Check the app's Mode 06 catalyst margin over the next few drives;Replace the converter only after the above|catalytic converter 2009 Tacoma 4.0",
        "P0430|Catalyst efficiency below threshold (bank 2)|W|OK|Aging catalytic converter;Exhaust leak;Downstream O2 sensor;Past misfires|Fix misfire or fuel problems first;Check for exhaust leaks;Replace the converter only after the above|catalytic converter 2009 Tacoma 4.0",
        "P0441|EVAP purge flow incorrect|W|OK|Purge valve (VSV) sticking;Cracked EVAP hose|Inspect EVAP hoses;Test the purge valve|purge valve 2009 Tacoma",
        "P0442|EVAP small leak|W|OK|Gas cap seal;Cracked EVAP hose;Canister|Tighten or replace the gas cap first;Clear the code and see if it returns|gas cap 2009 Tacoma",
        "P0446|EVAP vent control|W|OK|Canister vent valve;Clogged vent filter (common after dusty trails);Hose|Inspect the canister vent filter and hoses|EVAP canister vent 2009 Tacoma",
        "P0455|EVAP large leak|W|OK|Gas cap missing or loose;Disconnected EVAP hose;Canister damage (check after trail rock hits)|Check the gas cap;Inspect EVAP hoses and the canister near the frame|gas cap 2009 Tacoma",
        "P0456|EVAP very small leak|W|OK|Gas cap seal;Small hose crack|Replace the gas cap;Clear and monitor|gas cap 2009 Tacoma",
        "P2401|EVAP leak detection pump circuit low|W|OK|Leak detection pump (canister pump module);Wiring|Check wiring at the canister;Replace the pump module if confirmed|EVAP canister pump module 2009 Tacoma",
        "P2402|EVAP leak detection pump circuit high|W|OK|Leak detection pump;Wiring|Check wiring;Replace the pump module if confirmed|EVAP canister pump module 2009 Tacoma",
        "P2419|EVAP switching valve circuit low|W|OK|Switching valve in the canister pump module;Wiring|Check wiring;Replace the module if confirmed|EVAP canister pump module 2009 Tacoma",
        "P2420|EVAP switching valve circuit high|W|OK|Switching valve;Wiring|Check wiring;Replace the module if confirmed|EVAP canister pump module 2009 Tacoma",
        "P043E|EVAP leak detection reference orifice low flow|W|OK|Clogged canister filter or reference orifice (dust, water);Canister pump module|Check the canister air filter and hoses for dirt or water|EVAP canister pump module 2009 Tacoma",
        "P043F|EVAP leak detection reference orifice high flow|W|OK|Canister pump module;Hose|Inspect hoses;Replace the module if confirmed|EVAP canister pump module 2009 Tacoma",
        // Speed and idle
        "P0500|Vehicle speed sensor|A|GENTLE|Speed sensor;ABS/skid control signal;Wiring|Speedometer, shifting and cruise may act up;Check for ABS lights too;Check sensor connectors|vehicle speed sensor 2009 Tacoma 4WD",
        "P0505|Idle air control system|W|OK|Dirty throttle body;Vacuum leak|Clean the throttle body (electronic throttle: key off, don't force the plate);Check for vacuum leaks|throttle body cleaner",
        "P0506|Idle speed lower than expected|W|OK|Dirty throttle body;Heavy accessory load|Clean the throttle body|throttle body cleaner",
        "P0507|Idle speed higher than expected|W|OK|Vacuum leak;Throttle body|Check for vacuum leaks;Clean the throttle body|throttle body cleaner",
        "P0560|System voltage|A|GENTLE|Weak battery;Loose or corroded battery terminals or grounds;Alternator;Extra lighting load|Check the app's voltage readings;Clean and tighten the battery terminals and grounds;Have the battery and alternator load-tested|battery terminal cleaner",
        "P0604|ECM internal memory error|A|GENTLE|ECM fault;Low voltage events|Clear and see if it returns;Check battery and grounds|",
        "P0606|ECM processor fault|A|LIMIT|ECM fault;Power or ground problems|Check battery voltage and grounds;Have the ECM diagnosed|",
        "P0617|Starter relay circuit high|W|OK|Starter relay;Wiring|Check the starter relay and wiring|starter relay 2009 Tacoma",
        "P1604|Startability malfunction|W|OK|Weak battery or starter;Dirty throttle body;Fuel delivery|Check the battery (the app logs voltage at each start);Clean the throttle body|",
        "P1605|Rough idle / stall|W|OK|Dirty throttle body;Vacuum leak;Weak battery during start|Clean the throttle body;Check for vacuum leaks|throttle body cleaner",
        // Electronic throttle
        "P2111|Throttle actuator stuck open|C|STOP|Throttle body sticking (dirt, ice);Throttle motor|The ECM may limit power: stop safely;Inspect and clean the throttle body|throttle body 2009 Tacoma 4.0",
        "P2112|Throttle actuator stuck closed|C|STOP|Throttle body sticking;Throttle motor|The ECM may limit power: stop safely;Inspect and clean the throttle body|throttle body 2009 Tacoma 4.0",
        "P2118|Throttle actuator motor current range|A|LIMIT|Throttle motor;Connector;Wiring|Expect limp mode;Check the throttle body connector|throttle body 2009 Tacoma 4.0",
        "P2119|Throttle actuator range/performance|A|LIMIT|Dirty or sticking throttle body;Throttle motor|Expect limp mode;Clean the throttle body|throttle body 2009 Tacoma 4.0",
        "P2135|Throttle position sensor A/B correlation|A|LIMIT|Throttle body sensor;Connector|Expect limp mode;Check the connector;Replace the throttle body if confirmed|throttle body 2009 Tacoma 4.0",
        "P2120|Accelerator pedal position sensor D circuit|A|LIMIT|Pedal sensor;Connector|Expect limp mode;Check the pedal connector|accelerator pedal sensor 2009 Tacoma",
        "P2138|Accelerator pedal position sensor D/E correlation|A|LIMIT|Pedal sensor;Connector|Expect limp mode;Check the pedal connector|accelerator pedal sensor 2009 Tacoma",
        // Transmission (A750F)
        "P0705|Transmission range (park/neutral position) switch|A|GENTLE|Range switch dirty or wet (mud and water crossings);Switch adjustment;Wiring|Check the switch on the side of the transmission for mud or water;May cause no-start or wrong gear display|neutral safety switch 2009 Tacoma automatic",
        "P0711|Transmission fluid temperature sensor range|W|GENTLE|ATF temperature sensor;Wiring;Fluid level|Check ATF level;Inspect the sensor wiring|transmission fluid temperature sensor A750F",
        "P0712|Transmission fluid temperature sensor low|W|GENTLE|ATF temperature sensor;Wiring short|Check wiring|transmission fluid temperature sensor A750F",
        "P0713|Transmission fluid temperature sensor high|W|GENTLE|ATF temperature sensor;Open wiring|Check wiring|transmission fluid temperature sensor A750F",
        "P0715|Transmission input/turbine speed sensor|A|GENTLE|Speed sensor;Wiring|Shifting may be harsh;Check the sensor and connector|input speed sensor A750F",
        "P0717|Turbine speed sensor no signal|A|GENTLE|Speed sensor;Wiring|Check the sensor and connector|input speed sensor A750F",
        "P0741|Torque converter clutch stuck off|A|LIMIT|Low or wrong ATF (must be ATF WS);Lock-up solenoid (SL);Worn converter clutch|Check ATF level at temperature with the overflow-plug method;Avoid towing: an unlocked converter heats the fluid fast;Watch the app's converter slip reading|transmission solenoid A750F",
        "P0750|Shift solenoid A|A|LIMIT|Shift solenoid;Wiring;Dirty fluid|Check ATF level and condition;Have the solenoid tested|transmission solenoid A750F",
        "P0755|Shift solenoid B|A|LIMIT|Shift solenoid;Wiring;Dirty fluid|Check ATF level and condition;Have the solenoid tested|transmission solenoid A750F",
        "P0770|Shift solenoid E|A|LIMIT|Shift solenoid;Wiring|Check ATF level and condition;Have the solenoid tested|transmission solenoid A750F",
        "P0776|Pressure control solenoid B performance|A|LIMIT|Solenoid;Low ATF;Valve body|Check ATF level;Have it diagnosed|transmission solenoid A750F",
        "P0894|Transmission component slipping|A|LIMIT|Low ATF;Worn clutches;Solenoid|Check ATF level now;Avoid heavy loads until diagnosed|",
        "P2714|Pressure control solenoid D performance (SLT)|A|LIMIT|SLT solenoid;Low ATF|Check ATF level;Have it diagnosed|transmission solenoid A750F",
        "P2716|Pressure control solenoid D electrical|A|LIMIT|Solenoid;Wiring|Have it diagnosed|transmission solenoid A750F",
        "P2757|Torque converter clutch pressure control solenoid performance|A|LIMIT|Lock-up solenoid;Low ATF|Check ATF level;Avoid towing|transmission solenoid A750F",
        "P2759|Torque converter clutch pressure control solenoid electrical|A|LIMIT|Solenoid;Wiring|Have it diagnosed|transmission solenoid A750F",
    };

    public static final class Entry {
        public final String code, title, partsQuery;
        public final Finding.Severity severity;
        public final Finding.Drive drive;
        public final String[] causes, steps;
        Entry(String code, String title, Finding.Severity sev, Finding.Drive drive, String[] causes, String[] steps, String parts) {
            this.code = code; this.title = title; this.severity = sev; this.drive = drive; this.causes = causes; this.steps = steps; this.partsQuery = parts;
        }
    }

    private static final Map<String, Entry> MAP = new HashMap<String, Entry>();
    static {
        for (String r : ROWS) {
            String[] f = r.split("\\|", -1);
            Finding.Severity sev = f[2].equals("C") ? Finding.Severity.CRITICAL : f[2].equals("A") ? Finding.Severity.WARNING : Finding.Severity.WATCH;
            Finding.Drive dr = Finding.Drive.valueOf(f[3]);
            MAP.put(f[0], new Entry(f[0], f[1], sev, dr, f[4].split(";"), f[5].split(";"), f[6]));
        }
    }

    public static int size() { return MAP.size(); }

    /** Knowledge for a code; falls back to a generic description by code range. */
    public static Entry lookup(String code) {
        Entry e = MAP.get(code);
        if (e != null) return e;
        return generic(code);
    }

    public static boolean isKnown(String code) { return MAP.containsKey(code); }

    private static Entry generic(String code) {
        String area;
        char sys = code.charAt(0);
        if (sys == 'C') area = "Chassis (ABS, VSC, 4WD) system";
        else if (sys == 'B') area = "Body system";
        else if (sys == 'U') area = "Network communication";
        else {
            boolean mfr = code.length() > 1 && code.charAt(1) == '1';
            int n;
            try { n = Integer.parseInt(code.substring(2, 3), 16); } catch (Exception ex) { n = -1; }
            switch (n) {
                case 0: case 1: case 2: area = "Fuel and air metering"; break;
                case 3: area = "Ignition system or misfire"; break;
                case 4: area = "Emissions controls"; break;
                case 5: area = "Speed, idle control or auxiliary inputs"; break;
                case 6: area = "Engine computer or its outputs"; break;
                case 7: case 8: case 9: area = "Transmission"; break;
                case 0xA: area = "Hybrid/propulsion"; break;
                default: area = "Powertrain";
            }
            if (mfr) area = area + " (Toyota-specific code)";
        }
        return new Entry(code, area + " code", Finding.Severity.WARNING, Finding.Drive.GENTLE,
                new String[]{"This code isn't in TacoLink's library yet; the factory repair manual (Toyota TIS) has the exact test procedure"},
                new String[]{"Note any symptoms and when it started", "Check the freeze-frame data saved with the code", "Look the code up in the repair manual or ask a shop"},
                code + " 2009 Toyota Tacoma");
    }
}
