package com.tacolink.core.service;

import java.util.ArrayList;
import java.util.List;

import static com.tacolink.core.service.MaintenanceItem.WHEN_DIRT;
import static com.tacolink.core.service.MaintenanceItem.WHEN_TOWING;

/**
 * The owner's maintenance list for a 2009 Tacoma 4.0L V6 (1GR-FE) 4WD automatic, with fluid specs and capacities
 * from the 2009 Owner's Manual (section 6-1).
 */
public final class TacomaSchedule {
    private TacomaSchedule() {}

    private static final int M6 = 183, M18 = 548, W1 = 7, W2 = 14, M1 = 30, M3 = 91;
    private static final int Y1 = 365, Y2 = 730, Y3 = 1096, Y5 = 1826, Y6 = 2191;

    private static final String BOLT = "Check each bolt with a torque wrench to its spec; look for shiny wear marks or rust streaks that show movement.";

    public static List<MaintenanceItem> items() {
        List<MaintenanceItem> l = new ArrayList<MaintenanceItem>();
        // Engine and fluids
        l.add(new MaintenanceItem("oil", "Engine oil change", 5000, M6,
                "5.5 qt with filter, ILSAC 5W-30 (Owner's Manual p. 469). Reset the oil reminder: with the odometer showing, turn the key off, "
                        + "then hold the trip reset button while turning the key to ON until the display reads 000000 (p. 361)."));
        l.add(new MaintenanceItem("oil_filter", "Engine oil filter replacement", 5000, M6,
                "The 1GR-FE uses a cartridge filter in a cap housing under the engine; replace the cap O-ring and drain plug gasket too."));
        l.add(new MaintenanceItem("cabin_filter", "Cabin air filter replacement", 20000, Y2,
                "Behind the glovebox. Dusty trails shorten its life."));
        l.add(new MaintenanceItem("air_filter", "Engine air filter replacement", 30000, Y3,
                "TacoLink also watches full-throttle airflow and warns if the filter looks restricted (dust gets past snorkels too)."));
        l.add(new MaintenanceItem("plugs", "Spark plug replacement", 30000, Y3,
                "DENSO K20HR-U11 or NGK LFR6C11, gap 0.043 in (1.1 mm) (p. 470)."));
        l.add(new MaintenanceItem("coolant", "Engine coolant replacement", 50000, Y5,
                "10.1 qt Toyota Super Long Life Coolant, pre-mixed 50/50 (p. 470). Bleed the air out after refilling."));
        l.add(new MaintenanceItem("front_diff", "Front differential fluid replacement", 15000, M18,
                "1.59 qt Toyota Differential Gear Oil LT 75W-85 GL-5 (p. 471)."));
        l.add(new MaintenanceItem("rear_diff", "Rear differential fluid replacement", 15000, M18,
                "3.12 qt Toyota Differential Gear Oil LT 75W-85 GL-5 (p. 471). Add friction modifier only if the diff is a limited-slip."));
        l.add(new MaintenanceItem("transfer", "Transfer case fluid replacement", 30000, Y3,
                "1.1 qt gear oil API GL-4 or GL-5, SAE 75W-90 (p. 473)."));
        l.add(new MaintenanceItem("atf", "Automatic transmission fluid replacement", 60000, Y6, 30000, Y3, WHEN_DIRT | WHEN_TOWING,
                "Toyota Genuine ATF WS only (p. 472). 30,000 mi / 3 years when used off-road or for towing (as set in Settings), "
                        + "otherwise 60,000 mi / 6 years. A pan drain-and-fill replaces only part of the 11.5 qt; set the level with the "
                        + "overflow-plug method at the specified fluid temperature (TacoLink shows ATF temperature).", false));
        l.add(new MaintenanceItem("brake_fluid", "Brake fluid replacement", 30000, Y2, "DOT 3 (p. 474). Bleed every corner until the fluid runs clean."));
        l.add(new MaintenanceItem("ps_fluid", "Power steering fluid replacement", 30000, Y3, "Automatic transmission fluid DEXRON II or III (p. 475)."));
        l.add(new MaintenanceItem("serp_belt", "Serpentine belt replacement", 60000, Y5, "Check the idler pulleys and tensioner while it's off."));
        l.add(new MaintenanceItem("pcv", "PCV valve replacement", 30000, Y3, "A sticking PCV valve can cause lean fuel trims and oil consumption."));
        // Driveshaft
        l.add(new MaintenanceItem("ujoint_lube", "Driveshaft U-joint lubrication", 5000, M6, "Lithium chassis grease NLGI No. 2 (p. 475). Pump until fresh grease shows at all four caps."));
        l.add(new MaintenanceItem("slip_yoke", "Driveshaft slip yoke lubrication", 5000, M6, "Molybdenum-disulfide lithium grease NLGI No. 2 or lithium grease NLGI No. 2 (p. 475)."));
        l.add(new MaintenanceItem("dc_joint", "Driveshaft double Cardan joint lubrication", 15000, M18, 0, 0, 0,
                "If equipped. Use a needle-tip grease adapter for the centering ball fitting.", true));
        l.add(new MaintenanceItem("flange_bolts", "Driveshaft flange bolt re-torque", 5000, M6, BOLT));
        // Chassis and bolts
        l.add(new MaintenanceItem("chassis_fasteners", "Chassis fastener re-torque", 5000, M6, BOLT));
        l.add(new MaintenanceItem("susp_bolts", "Suspension bolt re-torque", 5000, M6,
                "Control arm, shock and spring bolts. Torque control-arm pivot bolts with the truck at ride height so the bushings aren't preloaded."));
        l.add(new MaintenanceItem("uca_grease", "Grease JBA UCAs", 3500, M6,
                "Grease the JBA upper control arm ball joints and pivot bushings through their zerk fittings until fresh grease shows. "
                        + "Wipe off the old grease and dirt first; do it sooner after water crossings or mud."));
        l.add(new MaintenanceItem("seat_bolts", "Seat mounting bolt re-torque", 5000, M6, BOLT));
        l.add(new MaintenanceItem("ubolts", "Rear axle U-bolt re-torque", 5000, M6, "Tighten in a cross pattern; new springs settle, so check these early and often."));
        l.add(new MaintenanceItem("front_bumper", "Front bumper mounting bolt re-torque", 5000, M6, BOLT));
        l.add(new MaintenanceItem("rear_bumper", "Rear bumper mounting bolt re-torque", 5000, M6, BOLT));
        l.add(new MaintenanceItem("winch_bolts", "Winch mounting bolt re-torque", 5000, M6, BOLT));
        // Brakes, wheels and tires
        l.add(new MaintenanceItem("rear_brake_adj", "Rear brake adjuster cleaning and adjustment", 15000, Y1,
                "Clean mud out of the drums, free up the star adjuster, and check shoe wear (limit 0.04 in / 1.0 mm, p. 474)."));
        l.add(new MaintenanceItem("tire_rotation", "Tire rotation", 5000, M6, "A 5-tire rotation with a matching spare evens out wear on the 285/75R16s."));
        l.add(new MaintenanceItem("alignment", "Wheel alignment", 10000, Y1, "Lifted trucks drift out of alignment faster; check after hard trail hits."));
        l.add(new MaintenanceItem("balance", "Wheel balancing", 10000, Y1, "Mud packed inside the wheels causes vibration that feels like an imbalance; clean them first."));
        l.add(new MaintenanceItem("lug_torque", "Wheel lug nut torque check", 5000, M6, "85 ft·lbf for factory wheels (p. 475); use your wheel maker's spec for aftermarket wheels."));
        l.add(new MaintenanceItem("tire_pressure", "Tire pressure adjustment", 0, W2,
                "Set cold. LT285/75R16s need more pressure than the stock P-metric tires; use the tire maker's load chart for your truck's weight."));
        l.add(new MaintenanceItem("spare_pressure", "Spare tire pressure adjustment", 0, W2, "Set it to your road pressure so it's ready to use."));
        // Electrical
        l.add(new MaintenanceItem("battery_test", "Battery load test", 0, M6,
                "Fully charged open voltage 12.6-12.8 V after 20 min with the key out (p. 471). TacoLink checks voltage at every start."));
        l.add(new MaintenanceItem("battery_terminals", "Battery terminal cleaning", 5000, M6, "Clean, tighten, then coat with dielectric grease."));
        l.add(new MaintenanceItem("alternator_test", "Alternator output test", 15000, Y1,
                "Expect 13.2-14.8 V running; TacoLink's voltage dial goes yellow below 13.3 V and red below 13.0 V."));
        // Body
        l.add(new MaintenanceItem("washer", "Windshield washer fluid refill", 0, W1, ""));
        l.add(new MaintenanceItem("door_hinges", "Door hinge lubrication", 0, Y1, "White lithium grease on hinges and door checks."));
        l.add(new MaintenanceItem("door_latches", "Door latch and lock lubrication", 0, Y1, "Dry graphite or PTFE in the lock cylinders, light grease on latches."));
        l.add(new MaintenanceItem("hood_latch", "Hood latch lubrication", 0, M6, ""));
        l.add(new MaintenanceItem("tailgate", "Tailgate hinge and latch lubrication", 0, Y1, ""));
        // Rust protection
        l.add(new MaintenanceItem("frame_drains", "Frame drain hole cleaning", 0, M6,
                "Flush the boxed frame sections; packed mud holds water against the steel. 2nd-gen Tacoma frames are known for rust."));
        l.add(new MaintenanceItem("woolwax", "Woolwax undercoating application", 0, Y1,
                "Wash and dry the underside first; get inside the boxed sections, spring hangers and crossmembers. Best done before winter."));
        // Off-road equipment checks
        l.add(new MaintenanceItem("winch_test", "Winch function test", 0, M3, "Spool out and back in under light load; check the line or rope for damage."));
        l.add(new MaintenanceItem("4wd_test", "4WD engagement function test", 0, M1,
                "Shift H2 → H4 → L4 and back (Owner's Manual p. 170-172). Exercising it keeps the actuator and front diff working."));
        l.add(new MaintenanceItem("locker_test", "Rear differential locker function test", 0, M1, 0, 0, 0,
                "If equipped. In L4 at a stop, engage the locker and confirm the indicator stops flashing (p. 178).", true));
        return l;
    }

    /** What to check after a water crossing (Toyota's "off-road daily maintenance"). */
    public static final String WATER_CHECK =
            "Check the front and rear differential, transfer case and transmission fluids for a milky color (water), clean mud from "
                    + "the brakes and driveline, and check the engine air filter. If any fluid looks milky, change it before driving far.";

    public static MaintenanceItem byId(String id) {
        for (MaintenanceItem i : items()) if (i.id.equals(id)) return i;
        return null;
    }
}
