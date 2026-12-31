package com.tacolink.app;

import com.tacolink.core.engine.TruckEngine;
import com.tacolink.core.remote.MiniHttpServer;
import com.tacolink.core.service.MaintenanceItem;
import com.tacolink.core.service.MaintenancePlanner;
import com.tacolink.core.service.ServiceRecord;
import com.tacolink.core.service.TacomaSchedule;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * What the "Edit from your computer" page can do: read the service log and add, change or delete mods, service
 * records and water crossings. No Android code in here, so it can be run and tested off the truck.
 */
final class RemoteApi implements MiniHttpServer.Handler {
    interface Source {
        TruckEngine engine();
        String pin();
        byte[] page();
    }

    private static final String JSON = "application/json; charset=utf-8";
    private final Source src;
    private int badPins;
    private long lockedUntil;

    RemoteApi(Source src) { this.src = src; }

    @Override
    public MiniHttpServer.Response handle(MiniHttpServer.Request r) throws Exception {
        if (r.method.equals("GET") && (r.path.equals("/") || r.path.equals("/index.html")))
            return new MiniHttpServer.Response(200, "text/html; charset=utf-8", src.page());
        if (!r.path.startsWith("/api/")) return null;
        String err = checkPin(r.header("x-pin"));
        if (err != null) return new MiniHttpServer.Response(403, JSON, new JSONObject().put("error", err).toString());
        return new MiniHttpServer.Response(200, JSON, api(r.method, r.path, r.bodyText()));
    }

    private synchronized String checkPin(String given) {
        long now = System.currentTimeMillis();
        if (now < lockedUntil) return "Too many wrong PINs. Wait a minute and try again.";
        if (src.pin().equals(given)) { badPins = 0; return null; }
        if (++badPins >= 5) { badPins = 0; lockedUntil = now + 60000; }
        return "Wrong PIN. It's shown in TacoLink under Settings → Edit from your computer.";
    }

    private String api(String method, String path, String body) throws Exception {
        TruckEngine e = src.engine();
        if (method.equals("GET") && path.equals("/api/state")) return state(e).toString();
        if (method.equals("POST") && path.equals("/api/save")) {
            JSONObject j = new JSONObject(body);
            String kind = j.optString("kind", "service");
            long day = j.optLong("day", e.today());
            if (day > e.today()) day = e.today();
            double odo = j.optDouble("odo", e.odometer());
            if (Double.isNaN(odo) || odo < 0) odo = e.odometer();
            String text = clip(j.optString("text", "").trim(), 500);
            String notes = clip(j.optString("notes", "").trim(), 1000);
            double cost = j.optDouble("cost", 0);
            if (Double.isNaN(cost) || cost < 0) cost = 0;
            ServiceRecord r;
            if (kind.equals("mod")) {
                if (text.length() == 0) return err("Type what you installed.");
                r = new ServiceRecord(day, odo, text, ServiceRecord.MODIFICATION);
            } else if (kind.equals("water")) {
                r = ServiceRecord.waterCrossing(day, odo, notes);
            } else {
                List<String> ids = new ArrayList<String>();
                JSONArray a = j.optJSONArray("items");
                for (int i = 0; a != null && i < a.length(); i++) {
                    String id = a.optString(i, "");
                    if (TacomaSchedule.byId(id) != null && !ids.contains(id)) ids.add(id);
                }
                if (ids.isEmpty()) return err("Tick at least one item that was done.");
                StringBuilder names = new StringBuilder();
                for (String id : ids) { if (names.length() > 0) names.append("; "); names.append(TacomaSchedule.byId(id).name); }
                r = new ServiceRecord(day, odo, text.length() > 0 ? text : names.toString(), ids.toArray(new String[0]));
            }
            r.notes = notes;
            r.cost = cost;
            long replace = j.optLong("id", 0);
            if (replace > 0) e.deleteService(replace);
            e.logService(r);
            return new JSONObject().put("ok", true).toString();
        }
        if (method.equals("POST") && path.equals("/api/delete")) {
            long id = new JSONObject(body).optLong("id", 0);
            if (id > 0) e.deleteService(id);
            return new JSONObject().put("ok", true).toString();
        }
        return err("Unknown request.");
    }

    private static String err(String m) throws Exception { return new JSONObject().put("error", m).toString(); }

    private static String clip(String s, int n) { return s.length() > n ? s.substring(0, n) : s; }

    private static JSONObject state(TruckEngine e) throws Exception {
        JSONObject o = new JSONObject();
        o.put("odometer", Math.round(e.odometer()));
        o.put("today", e.today());
        JSONArray items = new JSONArray();
        for (MaintenanceItem it : TacomaSchedule.items()) items.put(new JSONObject().put("id", it.id).put("name", it.name));
        o.put("items", items);
        JSONArray due = new JSONArray();
        try {
            for (MaintenancePlanner.Due d : e.maintenance()) {
                if (d.status == MaintenancePlanner.Status.SERVICE || d.status == MaintenancePlanner.Status.OK)
                    due.put(new JSONObject().put("name", d.item.name).put("status", d.status.name()));
            }
        } catch (RuntimeException ex) { }
        o.put("due", due);
        JSONArray recs = new JSONArray();
        for (ServiceRecord r : e.store().loadRecords()) {
            JSONArray ids = new JSONArray();
            for (String id : r.itemIds) ids.put(id);
            recs.put(new JSONObject().put("id", r.id).put("day", r.epochDay).put("odo", Math.round(r.odometer))
                    .put("text", r.description).put("notes", r.notes == null ? "" : r.notes).put("cost", r.cost)
                    .put("items", ids)
                    .put("kind", r.isModification() ? "mod" : r.itemIds.contains(ServiceRecord.WATER_CROSSING) ? "water" : "service"));
        }
        o.put("records", recs);
        return o;
    }
}
