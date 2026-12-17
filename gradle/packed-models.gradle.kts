import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

// A flat-shaded triangle uses one UV for all three corners. Forge derives its normal from the positions.
fun packModel(name: String) {
    val directory = "assets/sciencenotleisure/models"
    val pack = tasks.register("packModel_$name") {
        inputs.file(layout.projectDirectory.file("src/main/resources/$directory/$name.obj"))
        outputs.file(layout.buildDirectory.file("generated/models/$name.tri"))
        doLast {
            val vertices = ByteArrayOutputStream()
            val palette = ByteArrayOutputStream()
            val indices = ByteArrayOutputStream()
            val colors = ByteArrayOutputStream()
            val positions = DataOutputStream(vertices)
            val coordinates = DataOutputStream(palette)
            val deltas = DataOutputStream(indices)
            var previous = 0
            val whitespace = Regex("\\s+")
            inputs.files.singleFile.forEachLine(Charsets.UTF_8) { line ->
                val entry = line.substringBefore('#').trim()
                if (entry.isEmpty()) return@forEachLine
                when (entry.substringBefore(' ')) {
                    "v" -> {
                        val fields = entry.split(whitespace)
                        require(fields.size == 4) { "Expected XYZ position in $entry" }
                        for (i in 1..3) positions.writeFloat(fields[i].toFloat())
                    }

                    "vt" -> {
                        val fields = entry.split(whitespace)
                        require(fields.size == 3) { "Expected UV coordinates in $entry" }
                        coordinates.writeFloat(fields[1].toFloat())
                        coordinates.writeFloat(1f - fields[2].toFloat())
                    }

                    "f" -> {
                        val fields = entry.split(whitespace)
                        require(fields.size == 4) { "Expected a triangle in $entry" }
                        var color = -1
                        for (i in 1..3) {
                            val corner = fields[i].split('/')
                            val vertex = corner[0].toInt() - 1
                            val uv = corner[1].toInt() - 1
                            require(vertex in 0 until vertices.size() / 12 && uv in 0 until palette.size() / 8) {
                                "Invalid vertex or UV index in $entry"
                            }
                            require(color == -1 || color == uv) { "Expected one UV per face in $entry" }
                            color = uv
                            // Adjacent indices tend to be close. Store differences modulo 65536 for ZIP compression.
                            deltas.writeShort(vertex - previous)
                            previous = vertex
                        }
                        colors.write(color)
                    }
                }
            }
            val vertexCount = vertices.size() / 12
            val paletteSize = palette.size() / 8
            require(vertexCount in 1..65535 && paletteSize in 1..256 && colors.size() in 1..1_000_000) {
                "Model exceeds TRI1 limits or has no triangles"
            }
            DataOutputStream(outputs.files.singleFile.outputStream().buffered()).use { output ->
                output.writeBytes("TRI1")
                output.writeShort(vertexCount)
                output.writeShort(paletteSize)
                output.writeInt(colors.size())
                vertices.writeTo(output)
                palette.writeTo(output)
                indices.writeTo(output)
                colors.writeTo(output)
            }
        }
    }
    tasks.named<ProcessResources>("processResources") {
        exclude("$directory/$name.obj", "$directory/$name.mtl")
        from(pack) { into(directory) }
    }
}

packModel("twilight_sword")
