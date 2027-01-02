package jandaira.samples.adapters

import javax.sql.DataSource

/** Fala com o banco sem o Panache, de propósito, para `ArchitectureTest` provar que a regra reprova. */
class AdapterUsingDataSource(val database: DataSource)
