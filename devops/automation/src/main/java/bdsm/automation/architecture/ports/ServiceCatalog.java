package bdsm.automation.architecture.ports;

import bdsm.automation.architecture.model.CatalogEntry;

import java.util.List;

public interface ServiceCatalog {

    List<CatalogEntry> entries(String consulAddress, String service);
}
