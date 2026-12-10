package de.dsadm.klartext.stt.model

/**
 * The two small models that tell meeting speakers apart, both language-independent:
 *
 * - pyannote segmentation 3.0 (MIT, © CNRS), ONNX export by the sherpa-onnx author on Hugging Face,
 *   pinned to one revision. sherpa-onnx's GitHub release has the same export only as a .tar.bz2,
 *   and [ModelStore] downloads single files without unpacking.
 * - 3D-Speaker CAM++ speaker embedding trained on VoxCeleb (Apache-2.0). The same file as in
 *   sherpa-onnx's GitHub release `speaker-recongition-models` (sic, identical SHA-256), but taken
 *   from the sherpa-onnx author's Hugging Face mirror at a fixed revision: release assets can be
 *   replaced, a revision can't.
 *
 * Size and SHA-256 pin both files so they can never drift.
 */
object SpeakerModels {
    const val SEGMENTATION_FILE = "pyannote-segmentation-3-0.onnx"
    const val EMBEDDING_FILE = "3dspeaker_speech_campplus_sv_en_voxceleb_16k.onnx"

    val spec = ModelSpec(
        id = "speaker-diarization",
        files = listOf(
            ModelFile(
                name = SEGMENTATION_FILE,
                url = "https://huggingface.co/csukuangfj/sherpa-onnx-pyannote-segmentation-3-0/resolve/" +
                    "9403a6902bb58e3d5ae8c7e77c3422de279db2e0/model.onnx",
                sizeBytes = 5_992_913,
                sha256 = "220ad67ca923bef2fa91f2390c786097bf305bceb5e261d4af67b38e938e1079",
            ),
            ModelFile(
                name = EMBEDDING_FILE,
                url = "https://huggingface.co/csukuangfj/speaker-embedding-models/resolve/" +
                    "7829dca2f727a909e19d85983779c16db91a8f98/$EMBEDDING_FILE",
                sizeBytes = 29_596_979,
                sha256 = "98daf9bcf1c8abf3db374fec4c27a5eda7c58705bb3f180d057b085a72a88bb5",
            ),
        ),
    )
}
