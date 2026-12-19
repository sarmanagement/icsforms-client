// SPDX-License-Identifier: GPL-3.0-or-later
package org.sarmanagement.icsforms.ui;

import org.junit.jupiter.api.Test;
import org.sarmanagement.icsforms.model.AppData;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Verifies role banner incident identification. */
class RolePanelSupportTest {
	@Test
	void incidentLabelShowsNameThenNumberAndOmitsBlankNumber() {
		AppData data = new AppData();
		data.getIncidentContext().setIncidentName("Lost hiker");
		assertEquals("Lost hiker", RolePanelSupport.incidentLabel(data));
		data.getForm201().setIncidentNumber("INC-77");
		assertEquals("Lost hiker INC-77", RolePanelSupport.incidentLabel(data));
	}
}
