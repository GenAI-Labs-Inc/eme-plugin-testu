import org.entermediadb.asset.MediaArchive

// Thin: the rule lives in tech.genailabs.tutor.SupervisorDigest.
MediaArchive archive = context.getPageValue("mediaarchive")
int sent = archive.getModuleManager().getBean("TestULearningModule").upkeepDigest(archive)
if (sent > 0) log.info("testu upkeepdigest: " + sent + " sent")
