# Pin first, distance instead of barangay lists

**Why:** the forms ask for a barangay and a pin that nobody checks against each other, and the free map is outdated,
so people do not know which one counts. Approved by the owner on 2026-12-27.

**Goals**
1. Hired gigsters and providers open the gig pin in Google Maps or Waze, only after both sides accept.
2. The Screening popup says what opens now (chat) and what opens later (phone, landmark, exact place).
3. Cards say "About 3 km away"; Explore filters by any distance, 3, 5 or 10 km instead of a barangay list.
4. "I'm here now, use my location" is the main way to set a pin.
5. Barangay and city are a person's address on their profile ("Lives in Anupul, Bamban", like Facebook), never the place of a
   gig, booking or order. Those forms stop asking for it. Landmark is more visible. (Owner's correction, 2026-12-27.)

**Rules**
- A private pin (gig, home, service base) is snapped to a coarse grid before measuring, then rounded to whole km, so moving
  your own pin around cannot find someone's house. Store and property pins are already public and stay exact.
- The map never names the barangay. People choose it.
- Place of the work = pin + landmark, or "No fixed place". The server stores a blank barangay for these and still accepts the old fields.
- Stores, services and stays keep a barangay: it is the business address.
- Gigs without a pin are left out only while a distance is chosen.
- The admin area report counts gigs and orders where the customer lives.

**Approaches considered:** auto-naming the barangay from the map (map too old), keeping both with a warning (asks twice),
removing the barangay (alerts, admin report and pinless cards need it), satellite photos (needs another account; Google Maps covers it).

**Not doing:** a limit to Bamban, live-GPS distance for guests, new map provider.
